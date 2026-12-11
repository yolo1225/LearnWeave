"""持久化 PDF attempt、供应商 batch 检查点和待校对候选。"""
from hashlib import sha256
import json
import time
import uuid

from sqlalchemy import delete, select, update
from sqlalchemy.exc import IntegrityError
from cryptography.hazmat.primitives.ciphers.aead import AESGCM

from app.db import PdfArtifact, PdfExecution


class ExecutionConflict(ValueError):
    pass


class PdfExecutionStore:
    def __init__(self, factory):
        self.factory = factory

    def accept(self, job_id, attempt, input_hash, config_hash, config_version,
               task_token_hash="0" * 64, config_payload=None):
        key = (str(job_id), attempt)
        try:
            with self.factory.begin() as db:
                db.add(PdfExecution(job_id=key[0], attempt=attempt, input_hash=input_hash,
                    config_hash=config_hash, config_version=config_version, task_token_hash=task_token_hash,
                    config_payload=config_payload or {}, updated_at_epoch=int(time.time()),
                    ready_at_epoch=int(time.time()) + 3,
                    supplier_deadline_epoch=(int(time.time()) + int(config_payload["limits"]["supplierTimeoutSeconds"])
                        if config_payload and config_payload.get("limits", {}).get("supplierTimeoutSeconds") else None)))
        except IntegrityError:
            pass
        with self.factory() as db:
            row = db.get(PdfExecution, key)
            expected = (input_hash, config_hash, config_version, task_token_hash)
            actual = None if row is None else (row.input_hash, row.config_hash,
                                                row.config_version, row.task_token_hash)
            if actual != expected:
                raise ExecutionConflict("PDF_ATTEMPT_CONFLICT")
            return self.view(row)

    @staticmethod
    def view(row):
        return {"jobId": row.job_id, "attempt": row.attempt, "state": row.state,
                "batchId": row.batch_id, "failureCode": row.failure_code,
                "vendorCostBytes": row.vendor_cost_bytes}

    def claim(self, lease_seconds=900):
        token = str(uuid.uuid4())
        now = int(time.time())
        with self.factory.begin() as db:
            stale = db.scalar(select(PdfExecution).where(
                PdfExecution.state == "submitting", PdfExecution.batch_id.is_(None),
                PdfExecution.updated_at_epoch < now - lease_seconds
            ).with_for_update(skip_locked=True).limit(1))
            if stale:
                stale.state = "submission_unknown"
                stale.failure_code = "MINERU_SUBMISSION_UNKNOWN"
                stale.execution_lease_hash = None
                stale.updated_at_epoch = now
                return None
            row = db.scalar(select(PdfExecution).where(
                PdfExecution.state.in_(["accepted", "waiting_supplier", "processing"]),
                PdfExecution.ready_at_epoch <= now,
                (PdfExecution.execution_lease_hash.is_(None)
                 | (PdfExecution.updated_at_epoch < now - lease_seconds))
            ).order_by(PdfExecution.updated_at_epoch, PdfExecution.job_id)
                .with_for_update(skip_locked=True).limit(1))
            if row is None:
                return None
            row.execution_lease_hash = sha256(token.encode()).hexdigest()
            timed_out = row.supplier_deadline_epoch is not None and row.supplier_deadline_epoch <= now
            row.updated_at_epoch = now
            row.ready_at_epoch = now + 3
            return {"jobId": row.job_id, "attempt": row.attempt, "inputHash": row.input_hash,
                    "configHash": row.config_hash, "configVersion": row.config_version,
                    "batchId": row.batch_id, "state": row.state,
                    "taskTokenHash": row.task_token_hash, "workerToken": token, "timedOut": timed_out,
                    "configPayload": row.config_payload}

    def _fence(self, row, worker_token):
        if row.execution_lease_hash != sha256(worker_token.encode()).hexdigest():
            raise ExecutionConflict("PDF_WORKER_LEASE_LOST")

    def begin_submission(self, job_id, attempt, worker_token):
        with self.factory.begin() as db:
            row = db.get(PdfExecution, (str(job_id), attempt))
            if row is None or row.state != "accepted":
                return False
            self._fence(row, worker_token)
            row.state = "submitting"
            row.updated_at_epoch = int(time.time())
            return True

    def begin_poll(self, job_id, attempt, worker_token):
        with self.factory.begin() as db:
            row = db.get(PdfExecution, (str(job_id), attempt))
            if row is None or row.state not in {"accepted", "waiting_supplier", "processing"}:
                return False
            self._fence(row, worker_token)
            row.state = "processing"
            row.updated_at_epoch = int(time.time())
            return True

    def record_batch(self, job_id, attempt, batch_id, worker_token):
        with self.factory.begin() as db:
            row = db.get(PdfExecution, (str(job_id), attempt))
            if row is None or row.state != "submitting" or row.batch_id is not None:
                raise ExecutionConflict("PDF_CHECKPOINT_CONFLICT")
            self._fence(row, worker_token)
            row.state = "processing"
            row.batch_id = batch_id
            row.updated_at_epoch = int(time.time())

    def release(self, job_id, attempt, worker_token):
        with self.factory.begin() as db:
            row = db.get(PdfExecution, (str(job_id), attempt))
            if row is not None:
                self._fence(row, worker_token)
                if row.state == "processing" and row.batch_id:
                    row.state = "waiting_supplier"
                row.execution_lease_hash = None
                row.updated_at_epoch = int(time.time())
                row.ready_at_epoch = int(time.time()) + 3

    def get(self, job_id, attempt):
        with self.factory() as db:
            row = db.get(PdfExecution, (str(job_id), attempt))
            return None if row is None else self.view(row)

    def fail(self, job_id, attempt, worker_token, code):
        with self.factory.begin() as db:
            row = db.get(PdfExecution, (str(job_id), attempt))
            if row is None:
                return
            self._fence(row, worker_token)
            row.state = "failed"
            row.failure_code = code
            row.config_payload = None
            row.payload = None
            row.execution_lease_hash = None
            row.updated_at_epoch = int(time.time())

    def mark_candidate_ready(self, job_id, attempt, worker_token):
        with self.factory.begin() as db:
            row = db.get(PdfExecution, (str(job_id), attempt))
            if row is None or row.state != "processing":
                raise ExecutionConflict("PDF_TASK_STATE_CONFLICT")
            self._fence(row, worker_token)
            row.state = "awaiting_review"
            row.execution_lease_hash = None
            row.updated_at_epoch = int(time.time())

    def unknown(self, job_id, attempt, worker_token):
        with self.factory.begin() as db:
            row = db.get(PdfExecution, (str(job_id), attempt))
            if row is not None:
                self._fence(row, worker_token)
                row.state = "submission_unknown"
                row.failure_code = "MINERU_SUBMISSION_UNKNOWN"
                row.config_payload = None
                row.execution_lease_hash = None
                row.updated_at_epoch = int(time.time())

    def complete_review_transfer(self, job_id, attempt, worker_token, payload):
        """Java已确认候选及图像落地后，Python仅保留不含正文/凭据的状态摘要。"""
        with self.factory.begin() as db:
            row = db.get(PdfExecution, (str(job_id), attempt))
            if row is None or row.state != "processing":
                raise ExecutionConflict("PDF_TASK_STATE_CONFLICT")
            self._fence(row, worker_token)
            row.payload = {"candidateHash": sha256(json.dumps(payload, sort_keys=True,
                ensure_ascii=False, separators=(",", ":")).encode()).hexdigest(),
                "pageCount": len(payload.get("pages", [])),
                "blockCount": len(payload.get("blocks", []))}
            row.config_payload = None
            row.result_lease_hash = None
            row.state = "awaiting_review"
            row.execution_lease_hash = None
            row.updated_at_epoch = int(time.time())
            row.ready_at_epoch = int(time.time()) + 2
            db.execute(delete(PdfArtifact).where(PdfArtifact.job_id == str(job_id),
                PdfArtifact.attempt == attempt))

    def save_artifact(self, job_id, attempt, artifact_id, metadata, data, max_bytes, remaining_bytes):
        if not data or len(data) > max_bytes or len(data) > remaining_bytes:
            raise ExecutionConflict("PDF_RESOURCE_LIMIT")
        with self.factory.begin() as db:
            row = db.get(PdfExecution, (str(job_id), attempt))
            if row is None or row.state != "processing":
                raise ExecutionConflict("PDF_TASK_STATE_CONFLICT")
            existing = db.get(PdfArtifact, (str(job_id), attempt, artifact_id))
            if existing is not None:
                if existing.payload != metadata or existing.data != data:
                    raise ExecutionConflict("PDF_ARTIFACT_CONFLICT")
                return
            db.add(PdfArtifact(job_id=str(job_id), attempt=attempt, artifact_id=artifact_id,
                               payload=metadata, data=data))
            row.vendor_cost_bytes += len(data)

    def result(self, job_id, attempt, task_token_hash):
        with self.factory() as db:
            row = db.get(PdfExecution, (str(job_id), attempt))
            if (row is None or row.state != "awaiting_review" or row.payload is None
                    or row.payload.get("schemaVersion") != "source-processing-2"
                    or row.task_token_hash != task_token_hash):
                return None
            return row.payload

    def artifact(self, job_id, attempt, artifact_id, task_token_hash):
        with self.factory() as db:
            row = db.get(PdfExecution, (str(job_id), attempt))
            if row is None or row.task_token_hash != task_token_hash:
                return None
            artifact = db.get(PdfArtifact, (str(job_id), attempt, str(artifact_id)))
            if artifact is None:
                return None
            return artifact.payload, artifact.data


def _java_request(settings, path, *, method="GET", task_token=None, body=None, content=None, headers=None):
    import httpx
    request_headers = {"Authorization": "Bearer " + settings.data["server"]["serviceToken"]}
    if task_token:
        request_headers["X-Task-Token"] = task_token
    if headers:
        request_headers.update(headers)
    with httpx.Client(timeout=30, trust_env=False, follow_redirects=False) as client:
        response = client.request(method, settings.data["java"]["baseUrl"].rstrip("/") + path,
                                  headers=request_headers, json=body, content=content)
    return response


def process_pdf_once(settings, factory, transport=None):
    import base64
    import logging
    import tempfile
    from pathlib import Path
    from uuid import NAMESPACE_URL, uuid5
    from app.mineru_client import MinerUError, submit_pdf
    from app.pdf_candidate import Artifact, PdfLimits
    from app.pdf_normalization import normalize_candidate

    store = PdfExecutionStore(factory)
    task = store.claim()
    if task is None:
        return False
    job, attempt, worker_token = task["jobId"], task["attempt"], task["workerToken"]
    config = task["configPayload"]
    try:
        encrypted = base64.b64decode(config["mineruCredentialsCiphertext"], validate=True)
        secret_key = sha256(settings.data["server"]["serviceToken"].encode()).digest()
        credentials = json.loads(AESGCM(secret_key).decrypt(encrypted[:12], encrypted[12:], job.encode()))
        mineru_token, java_token = credentials["apiKey"], credentials["taskToken"]
    except Exception:
        store.fail(job, attempt, worker_token, "PDF_CREDENTIALS_UNAVAILABLE")
        return True
    if task.get("timedOut"):
        code = "MINERU_SUPPLIER_TIMEOUT"
        try:
            store.fail(job, attempt, worker_token, code)
        except Exception:
            logging.getLogger("learnweave.pdf_worker").warning("pdf_worker_failure errorCode=PDF_WORKER_FENCE_LOST")
        failure = _java_request(settings, f"/internal/v1/pdf-review-candidates/{job}/{attempt}/failure",
            method="POST", task_token=java_token, body={"failureCode": code})
        if failure.status_code not in {200, 202, 404}:
            logging.getLogger("learnweave.pdf_worker").warning("pdf_worker_status outcome=failure")
        return True
    try:
        limits = PdfLimits.model_validate(config["limits"])
        response = _java_request(settings,
            f"/internal/v1/source-processing-inputs/{job}/pdf?attempt={attempt}", task_token=java_token)
        if response.status_code != 200:
            raise MinerUError("PDF_INPUT_UNAVAILABLE", retryable=response.status_code >= 500)
        original = response.content
        if (len(original) < 1 or len(original) > limits.maxInputBytes
                or sha256(original).hexdigest() != task["inputHash"]):
            raise MinerUError("INVALID_PDF_INPUT")
        if task["state"] == "accepted":
            if not store.begin_submission(job, attempt, worker_token):
                return True
            first = True
        else:
            if not store.begin_poll(job, attempt, worker_token):
                return True
            first = False
        with tempfile.TemporaryDirectory(prefix="learnweave-pdf-") as directory:
            path = Path(directory) / "original.pdf"
            path.write_bytes(original)
            candidate = submit_pdf(path, mineru_token, config["mineruModelVersion"],
                batch_id=None if first else task["batchId"],
                on_batch_created=lambda batch: store.record_batch(job, attempt, batch, worker_token),
                transport=transport,
                poll_interval=0, max_polls=1, max_archive_bytes=limits.maxArchiveBytes,
                archive_entry_limit=limits.maxArchiveEntries,
                max_uncompressed_bytes=limits.maxUncompressedBytes, max_json_bytes=limits.maxJsonBytes,
                max_image_bytes=limits.maxImageBytes, max_image_pixels=limits.maxImagePixels)
        if candidate["state"] != "done":
            # Batch ID is checkpointed before upload; later polls never submit or upload again.
            store.release(job, attempt, worker_token)
            return True
        raw_blocks = candidate["blocks"]
        pages = max((block["page_idx"] for block in raw_blocks), default=-1) + 1
        artifact_refs = {}
        derived_bytes = 0
        from pathlib import PurePosixPath
        base = PurePosixPath(candidate["contentListPath"]).parent
        for name, result in candidate["artifacts"].items():
            page_numbers = {block["page_idx"] + 1 for block in raw_blocks if block.get("img_path")
                            and str(base / PurePosixPath(block["img_path"])) == name}
            page = min(page_numbers) if page_numbers else 1
            artifact_id = str(uuid5(NAMESPACE_URL, f"{job}:{attempt}:{name}:{result['sha256']}"))
            metadata = {key: result[key] for key in ("mediaType", "byteSize", "width", "height", "sha256")}
            store.save_artifact(job, attempt, artifact_id, metadata, result["data"],
                limits.maxImageBytes, limits.maxDerivedBytes-derived_bytes)
            derived_bytes += len(result["data"])
            artifact_refs[name] = Artifact(artifactId=artifact_id, path=name, pageNumber=page,
                mediaType=result["mediaType"], byteSize=result["byteSize"], width=result["width"],
                height=result["height"], sha256=result["sha256"])
        # ZIP references resolve relative to the唯一 content-list目录；候选保留该安全相对路径。
        normalized = normalize_candidate(raw_blocks, job_id=job,
            source_version_id=config["sourceVersionId"], attempt=attempt,
            config_version=task["configVersion"], config_hash=task["configHash"],
            input_hash=task["inputHash"], page_count=pages, limits=limits, artifact_refs=artifact_refs)
        result = _java_request(settings,
            f"/internal/v1/pdf-review-candidates/{job}/{attempt}", method="POST",
            task_token=java_token, body=normalized.model_dump(mode="json"))
        if result.status_code not in {200, 202}:
            raise MinerUError("PDF_CANDIDATE_PUBLISH_UNAVAILABLE", retryable=result.status_code >= 500)
        for artifact in normalized.artifacts:
            raw_path = artifact.path
            if raw_path is None:
                raise MinerUError("MISSING_PDF_ARTIFACT")
            raw = candidate["artifacts"][raw_path]
            upload_headers = {"Authorization": "Bearer " + settings.data["server"]["serviceToken"],
                "X-Task-Token": java_token, "Content-Type": artifact.mediaType,
                "X-Artifact-Page": str(artifact.pageNumber), "X-Artifact-Width": str(artifact.width),
                "X-Artifact-Height": str(artifact.height), "X-Artifact-SHA256": artifact.sha256}
            uploaded = _java_request(settings,
                f"/internal/v1/source-processing-inputs/pdf-review-candidates/{job}/{attempt}/artifacts/{artifact.artifactId}",
                method="POST", task_token=java_token, content=raw["data"], headers=upload_headers)
            if uploaded.status_code not in {200, 202}:
                raise MinerUError("PDF_ARTIFACT_STORE_UNAVAILABLE", retryable=uploaded.status_code >= 500)
        store.complete_review_transfer(job, attempt, worker_token, normalized.model_dump(mode="json"))
    except MinerUError as error:
        try:
            state = store.get(job, attempt)
            if state and state["state"] == "submitting" and not state["batchId"]:
                store.unknown(job, attempt, worker_token)
            elif error.retryable and state and state["batchId"]:
                store.release(job, attempt, worker_token)
            else:
                store.fail(job, attempt, worker_token, error.code)
        except Exception: logging.getLogger("learnweave.pdf_worker").warning("pdf_worker_failure errorCode=PDF_WORKER_FENCE_LOST")
        failure = _java_request(settings, f"/internal/v1/pdf-review-candidates/{job}/{attempt}/failure",
            method="POST", task_token=java_token, body={"failureCode": error.code})
        if failure.status_code not in {200, 202, 404}:
            logging.getLogger("learnweave.pdf_worker").warning("pdf_worker_status outcome=failure")
    except Exception as error:
        # 不记录SQL参数、资料内容或供应商凭据，仅保留安全诊断码。
        from sqlalchemy.exc import DBAPIError
        db_code = "none"
        if isinstance(error, DBAPIError):
            args = getattr(error.orig, "args", ())
            if args and isinstance(args[0], int):
                db_code = str(args[0])
        logging.getLogger("learnweave.pdf_worker").warning(
            "pdf_worker_failure jobId=%s attempt=%s errorType=%s dbCode=%s",
            job, attempt, type(error).__name__, db_code)
        try: store.release(job, attempt, worker_token)
        except Exception: pass
    return True
