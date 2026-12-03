import math
import logging
import uuid
import httpx
from langchain_core.embeddings import Embeddings
from app.db import Call
from app.indexing.chunking import token_bound

call_log = logging.getLogger("learnweave.embedding")


class IndexErrorCode(Exception):
    def __init__(self, code: str):
        self.code = code
        super().__init__(code)


class TrackedEmbeddings(Embeddings):
    def __init__(self, encoder, owner: str, reference: str):
        self.encoder = encoder
        self.owner = owner
        self.reference = reference

    def embed_documents(self, texts: list[str]) -> list[list[float]]:
        return self.encoder.encode(texts, self.owner, self.reference)

    def embed_query(self, text: str) -> list[float]:
        return self.embed_documents([text])[0]


class Embedding:
    def __init__(self, settings, sessions, transport=None):
        self.settings, self.sessions = settings, sessions
        self.transport = transport

    def record_call(self, owner, reference):
        if self.settings.blocked:
            raise IndexErrorCode(self.settings.blocked)
        with self.sessions.begin() as db:
            # 只记录调用身份；未知单价/金额为NULL，不冒充免费或已结算。
            call_id = str(uuid.uuid4())
            db.add(Call(id=call_id, owner=owner, reference=reference, state="pending",
                        reserved=None, price=None))
        return call_id

    def encode(self, texts, owner, reference):
        e = self.settings.data["embedding"]
        if not texts or len(texts) > min(10, e["batchSize"]):
            raise IndexErrorCode("INVALID_BATCH")
        bounds = [token_bound(text) for text in texts]
        if any(n == 0 or n > e["maxInputTokens"] for n in bounds):
            raise IndexErrorCode("EMBEDDING_INPUT_TOO_LARGE")
        call_id = self.record_call(owner, reference)
        try:
            with httpx.Client(timeout=httpx.Timeout(30, connect=2), transport=self.transport,
                              follow_redirects=False) as client:
                response = client.post(e["baseUrl"].rstrip("/") + "/embeddings",
                                       headers={"Authorization": "Bearer " + e["apiKey"]},
                                       json={"model": e["model"], "input": texts,
                                             "dimensions": e["dimensions"], "encoding_format": "float"})
            if response.status_code == 429:
                raise IndexErrorCode("EMBEDDING_RATE_LIMITED")
            if response.status_code >= 500:
                raise IndexErrorCode("EMBEDDING_UNAVAILABLE")
            if response.status_code != 200 or len(response.content) > 8 * 1024 * 1024:
                raise IndexErrorCode("EMBEDDING_REJECTED")
            data = response.json()
            items = sorted(data["data"], key=lambda x: x["index"])
            if len(items) != len(texts) or [x["index"] for x in items] != list(range(len(texts))):
                raise ValueError()
            vectors = [x["embedding"] for x in items]
            for v in vectors:
                if (len(v) != e["dimensions"] or any(type(n) not in {float, int} or not math.isfinite(n) for n in v)
                        or math.hypot(*v) == 0):
                    raise ValueError()
            tokens = data.get("usage", {}).get("total_tokens")
            if tokens is not None and (type(tokens) is not int or tokens < 0):
                raise ValueError()
            with self.sessions.begin() as db:
                call = db.get(Call, call_id)
                call.provider_id = str(data.get("id", ""))[:200]
                call.tokens = tokens
                call.state = "usage_recorded" if tokens is not None else "unknown"
            call_log.info("embedding_request outcome=success errorCode=none batchSize=%d usageKnown=%s",
                          len(texts), str(tokens is not None).lower())
            return vectors
        except Exception as error:
            # 超时/拒绝可能已计费；保留未知状态，不把金额填成0。
            with self.sessions.begin() as db:
                call = db.get(Call, call_id)
                call.state = "unknown"
            if isinstance(error, IndexErrorCode):
                call_log.warning("embedding_request outcome=failure errorCode=%s batchSize=%d", error.code, len(texts))
                raise
            call_log.warning("embedding_request outcome=failure errorCode=EMBEDDING_INVALID_OR_UNKNOWN batchSize=%d",
                             len(texts))
            raise IndexErrorCode("EMBEDDING_INVALID_OR_UNKNOWN") from None
