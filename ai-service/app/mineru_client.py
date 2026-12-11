"""MinerU v4 公共 API 的同步适配层；每次新 attempt 都提交完整 PDF。"""
from __future__ import annotations

from pathlib import Path
import re
from urllib.parse import urlparse
import time

import httpx

from app.mineru_archive import ArchiveError, read_candidate
from app.pdf_image import sanitize_image


API_BASE = "https://mineru.net/api/v4"
MAX_INPUT_BYTES = 200 * 1024 * 1024
MAX_ARCHIVE_BYTES = 512 * 1024 * 1024


class MinerUError(RuntimeError):
    """稳定错误码不包含供应商正文、凭据或临时授权 URL。"""

    def __init__(self, code: str, *, retryable: bool = False):
        self.code = code
        self.retryable = retryable
        super().__init__(code)


def _json(response):
    if response.status_code // 100 != 2:
        raise MinerUError("MINERU_HTTP_ERROR", retryable=response.status_code >= 500)
    try:
        body = response.json()
    except ValueError as error:
        raise MinerUError("MINERU_INVALID_RESPONSE") from error
    if not isinstance(body, dict) or body.get("code") != 0:
        raise MinerUError("MINERU_REQUEST_REJECTED")
    return body.get("data")


def _safe_download_url(url):
    parsed = urlparse(url)
    if parsed.scheme != "https" or not parsed.hostname or parsed.username or parsed.password:
        raise MinerUError("MINERU_INVALID_DOWNLOAD_URL")
    return url


def submit_pdf(path: Path, token: str, model_version: str, *,
               poll_interval: float = 5, max_polls: int = 120,
               transport=None, archive_entry_limit=20_000,
               max_uncompressed_bytes=1024 * 1024 * 1024,
               max_json_bytes=64 * 1024 * 1024,
               max_archive_bytes=MAX_ARCHIVE_BYTES, max_image_bytes=20_000_000,
               max_image_pixels=40_000_000,
               batch_id: str | None = None, on_batch_created=None):
    """上传完整 PDF、轮询 batch 并返回经 ZIP 安全检查的候选块。"""
    size = path.stat().st_size
    if size < 1 or size > MAX_INPUT_BYTES:
        raise MinerUError("PDF_INPUT_SIZE_INVALID")
    if not token or not model_version:
        raise MinerUError("MINERU_NOT_CONFIGURED")
    if type(max_archive_bytes) is not int or not 1 <= max_archive_bytes <= MAX_ARCHIVE_BYTES:
        raise MinerUError("PDF_ARCHIVE_LIMIT_INVALID")
    headers = {"Authorization": f"Bearer {token}"}
    timeout = httpx.Timeout(connect=10, read=30, write=120, pool=10)
    try:
        with httpx.Client(timeout=timeout, follow_redirects=False, trust_env=False,
                          transport=transport) as client:
            if batch_id is None:
                created = _json(client.post(f"{API_BASE}/file-urls/batch", headers=headers,
                    json={"model_version": model_version, "files": [{"name": path.name}]}))
                batch_id = created["batch_id"]
                urls = created["file_urls"]
                if (not isinstance(batch_id, str) or not re.fullmatch(r"[A-Za-z0-9_-]{1,200}", batch_id)
                        or not isinstance(urls, list) or len(urls) != 1):
                    raise MinerUError("MINERU_INVALID_RESPONSE")
                upload_url = _safe_download_url(urls[0])
                # 必须先提交持久 checkpoint；失败时绝不开始上传。
                if on_batch_created is not None:
                    on_batch_created(batch_id)
                with path.open("rb") as stream:
                    upload = client.put(upload_url, content=stream, timeout=timeout)
                if upload.status_code // 100 != 2:
                    raise MinerUError("MINERU_UPLOAD_FAILED", retryable=upload.status_code >= 500)
            elif not re.fullmatch(r"[A-Za-z0-9_-]{1,200}", batch_id):
                raise MinerUError("MINERU_INVALID_BATCH_ID")

            for _ in range(max_polls):
                state_data = _json(client.get(
                    f"{API_BASE}/extract-results/batch/{batch_id}", headers=headers))
                results = state_data.get("extract_result") if isinstance(state_data, dict) else None
                if not isinstance(results, list) or len(results) != 1:
                    raise MinerUError("MINERU_INVALID_RESPONSE")
                item = results[0]
                state = item.get("state")
                if state in {"failed", "error"}:
                    # 错误详情可能包含供应商正文，持久层只保存稳定错误码。
                    raise MinerUError("MINERU_PROCESSING_FAILED")
                if state == "done":
                    download_url = _safe_download_url(item.get("full_zip_url", ""))
                    # 流式读取并在每个分块检查体积，不能先把未知大小的 ZIP 装入内存。
                    from io import BytesIO
                    archive_data = BytesIO()
                    with client.stream("GET", download_url, timeout=httpx.Timeout(10, read=120),
                                       follow_redirects=False) as archive:
                        if archive.status_code // 100 != 2:
                            raise MinerUError("MINERU_RESULT_DOWNLOAD_FAILED",
                                              retryable=archive.status_code >= 500)
                        for chunk in archive.iter_bytes(64 * 1024):
                            if archive_data.tell() + len(chunk) > max_archive_bytes:
                                raise MinerUError("MINERU_RESULT_TOO_LARGE")
                            archive_data.write(chunk)
                    archive_data.seek(0)
                    # 内存文件避免临时目录残留；归档校验器不执行 ZIP 解压。
                    try:
                        candidate = read_candidate(archive_data,
                            max_entries=archive_entry_limit,
                            max_uncompressed_bytes=max_uncompressed_bytes,
                            max_json_bytes=max_json_bytes,
                            max_artifact_bytes=max_image_bytes)
                    except ArchiveError as error:
                        raise MinerUError(str(error)) from error
                    for name, raw in candidate["artifacts"].items():
                        try:
                            image = sanitize_image(raw, max_bytes=max_image_bytes,
                                                   max_pixels=max_image_pixels)
                        except ValueError as error:
                            raise MinerUError("INVALID_PDF_ARTIFACT") from error
                        candidate["artifacts"][name] = {
                            "data": image.data, "mediaType": image.media_type,
                            "byteSize": len(image.data), "width": image.width,
                            "height": image.height, "sha256": image.sha256}
                    return {"batchId": batch_id, "state": state, **candidate}
                if state not in {"pending", "waiting-file", "running", "converting"}:
                    raise MinerUError("MINERU_UNKNOWN_STATE")
                time.sleep(poll_interval)
    except MinerUError:
        raise
    except ArchiveError as error:
        raise MinerUError(str(error)) from error
    except (httpx.HTTPError, OSError, KeyError, TypeError, ValueError) as error:
        raise MinerUError("MINERU_TRANSPORT_FAILED", retryable=True) from error
    return {"batchId": batch_id, "state": "pending"}
