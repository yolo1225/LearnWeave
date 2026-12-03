from hashlib import sha256
from pathlib import Path
from tempfile import TemporaryDirectory
from typing import Literal
from uuid import UUID

import httpx
from langchain_core.document_loaders import BaseLoader
from langchain_core.documents import Document
from pydantic import BaseModel, ConfigDict, Field


class ProcessingCommand(BaseModel):
    model_config = ConfigDict(extra="forbid")
    schemaVersion: Literal["source-processing-1"]
    jobId: UUID
    sourceVersionId: UUID
    attempt: int = Field(ge=1)
    leaseToken: UUID
    mediaType: Literal["text/plain", "text/markdown"]
    processorVersion: Literal["utf8-text-1", "langchain-text-1"]
    configHash: str = Field(pattern=r"^[0-9a-f]{64}$")
    inputHash: str = Field(pattern=r"^[0-9a-f]{64}$")
    byteSize: int = Field(ge=1, le=20 * 1024 * 1024)


class ProcessingError(Exception):
    def __init__(self, code: str, status: int = 422):
        self.code = code
        self.status = status


class Utf8SourceLoader(BaseLoader):
    def __init__(self, path: Path, media_type: str):
        self.path = path
        self.media_type = media_type

    def lazy_load(self):
        try:
            with self.path.open(encoding="utf-8-sig", errors="strict") as stream:
                text = stream.read(1_000_001)
        except UnicodeDecodeError as exc:
            raise ProcessingError("INVALID_TEXT") from exc
        if len(text) > 1_000_000:
            raise ProcessingError("TEXT_TOO_LARGE")
        # Match the existing Java whitespace rule, including non-breaking spaces.
        if not text or all(
            (char.isspace() and char not in "\u0085\u00a0\u2007\u202f") for char in text
        ):
            raise ProcessingError("EMPTY_TEXT")
        if any((ord(char) < 32 or 127 <= ord(char) <= 159)
               and char not in "\n\t" for char in text):
            raise ProcessingError("INVALID_TEXT")
        yield Document(page_content=text, metadata={"mediaType": self.media_type})


def process_original(command: ProcessingCommand, settings, transport=None):
    endpoint = settings.data["java"]["baseUrl"].rstrip("/")
    headers = {
        "Authorization": "Bearer " + settings.data["server"]["serviceToken"],
        "X-Task-Token": str(command.leaseToken),
    }
    with TemporaryDirectory(prefix="learnweave-source-") as directory:
        path = Path(directory) / "original"
        digest = sha256()
        size = 0
        try:
            with httpx.Client(timeout=10, trust_env=False, transport=transport) as client:
                with client.stream("GET", f"{endpoint}/internal/v1/source-processing-inputs/{command.jobId}",
                                   params={"attempt": command.attempt}, headers=headers) as response:
                    if response.status_code in {404, 409, 410}:
                        raise ProcessingError("PROCESSING_INPUT_REVOKED", 409)
                    if response.status_code != 200:
                        raise ProcessingError("PROCESSING_INPUT_UNAVAILABLE", 503)
                    with path.open("wb") as stream:
                        for chunk in response.iter_bytes(65536):
                            size += len(chunk)
                            if size > command.byteSize:
                                raise ProcessingError("INPUT_CORRUPT")
                            digest.update(chunk)
                            stream.write(chunk)
        except (httpx.HTTPError, OSError) as exc:
            raise ProcessingError("PROCESSING_INPUT_UNAVAILABLE", 503) from exc
        if size != command.byteSize or digest.hexdigest() != command.inputHash:
            raise ProcessingError("INPUT_CORRUPT")
        text = Utf8SourceLoader(path, command.mediaType).load()[0].page_content
    blocks = [
        {"blockId": f"block-{ordinal}", "ordinal": ordinal, "text": text[start:start + 2000],
         "locator": {"kind": "textRange", "startCodePoint": start,
                     "endCodePoint": min(start + 2000, len(text))}}
        for ordinal, start in enumerate(range(0, len(text), 2000))
    ]
    return command.model_dump(mode="json", exclude={"inputHash", "byteSize", "mediaType"}) | {
        "blocks": blocks,
        "inputHash": command.inputHash,
        "resultHash": sha256(text.encode("utf-8")).hexdigest(),
    }
