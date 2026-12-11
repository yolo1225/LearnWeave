import argparse
import logging
import time
import json
from contextlib import asynccontextmanager
from datetime import timedelta
from pathlib import Path
import secrets
import threading
import uuid
import base64
from hashlib import sha256
from cryptography.hazmat.primitives.ciphers.aead import AESGCM
from typing import Literal

from fastapi import FastAPI, Depends, Header, HTTPException, Request, Query
from fastapi.exceptions import RequestValidationError
from fastapi.responses import JSONResponse
from starlette.exceptions import HTTPException as StarletteHTTPException
from pydantic import BaseModel, ConfigDict, Field
from langchain_core.runnables import RunnableLambda
from langsmith import tracing_context
from sqlalchemy import select, delete, func
from sqlalchemy.exc import IntegrityError
from app.config import Settings, digest
from app.request_limits import RequestBodyLimit
from app.db import sessions, Task, Chunk, Cleanup, ProcessingResult, PdfExecution, now
from app.pdf_execution import PdfExecutionStore, ExecutionConflict, _java_request, process_pdf_once
from app.indexing.embedding import Embedding, IndexErrorCode, TrackedEmbeddings
from app.indexing.vector_store import VectorStore
from app.indexing.worker import Worker
from app.source_processing import ProcessingCommand, ProcessingError, process_original

http_log = logging.getLogger("learnweave.http")


class UvicornProtocolWarningFilter(logging.Filter):
    def filter(self, record):
        return not (record.levelno == logging.WARNING and record.getMessage() in {
            "Invalid HTTP request received.",
            "Unsupported upgrade request.",
        })


class Command(BaseModel):
    model_config = ConfigDict(extra="forbid")
    schemaVersion: Literal["source-index-1"] = "source-index-1"
    buildId: uuid.UUID
    attempt: int = Field(ge=1, le=100)
    inputHash: str = Field(pattern=r"^[0-9a-f]{64}$")
    profile: str = Field(pattern=r"^[0-9a-f]{64}$")
    leaseToken: uuid.UUID


class Scope(BaseModel):
    model_config = ConfigDict(extra="forbid")
    buildId: uuid.UUID
    attempt: int = Field(ge=1)


class Retrieval(BaseModel):
    model_config = ConfigDict(extra="forbid")
    owner: str = Field(min_length=1, max_length=64)
    query: str = Field(min_length=1, max_length=1000)
    topK: int = Field(default=5, ge=1, le=20)
    scopes: list[Scope] = Field(max_length=100)
    profile: str


class Resolve(BaseModel):
    model_config = ConfigDict(extra="forbid")
    buildId: uuid.UUID
    attempt: int
    chunkIds: list[str] = Field(max_length=20)


class CleanupCommand(BaseModel):
    model_config = ConfigDict(extra="forbid")
    buildId: uuid.UUID


def create_app(settings, factory=None, vectors=None, transport=None, run_worker=True, config_path=None):
    factory = factory or sessions(settings)
    vectors = vectors or VectorStore(settings.data["chroma"])
    embedding = Embedding(settings, factory, transport)
    worker = Worker(settings, factory, vectors, embedding)
    pdf_store = PdfExecutionStore(factory)
    stop = threading.Event()

    def loop():
        next_processing_cleanup = 0
        while not stop.is_set():
            try:
                if time.monotonic() >= next_processing_cleanup:
                    with factory.begin() as db:
                        db.execute(delete(ProcessingResult).where(ProcessingResult.expires_at <= now()))
                    next_processing_cleanup = time.monotonic() + 60
                worker.clean_once()
                worker.run_once()
                process_pdf_once(settings, factory, transport=transport)
            except Exception as error:
                logging.getLogger("learnweave.worker").error(
                    "worker_loop outcome=failure errorCode=WORKER_LOOP_UNAVAILABLE errorType=%s",
                    type(error).__name__)
            stop.wait(1)

    @asynccontextmanager
    async def lifespan(app):
        thread = threading.Thread(target=loop, daemon=True) if run_worker else None
        if thread:
            thread.start()
        yield
        stop.set()
        if thread:
            thread.join(timeout=2)

    def auth(authorization: str | None = Header(default=None)):
        expected = "Bearer " + settings.data["server"]["serviceToken"]
        if authorization is None or not secrets.compare_digest(authorization, expected):
            raise HTTPException(401, "SERVICE_AUTH_REQUIRED")

    app = FastAPI(lifespan=lifespan, docs_url=None, redoc_url=None, openapi_url=None)
    from app.runtime_config import register_runtime_config
    register_runtime_config(app, settings, config_path, auth)

    @app.middleware("http")
    async def log_http_result(request: Request, call_next):
        started = time.monotonic()
        request_id = request.headers.get("x-request-id", "")
        if not request_id or len(request_id) > 128 or not all(c.isalnum() or c in "._-" for c in request_id):
            request_id = str(uuid.uuid4())
        request.state.request_id = request_id
        status = 500
        try:
            response = await call_next(request)
            status = response.status_code
            response.headers["X-Request-Id"] = request_id
            route = getattr(request.scope.get("route"), "path", "unmatched")
            code = getattr(request.state, "error_code", "none")
            http_log.log(logging.WARNING if status >= 400 else logging.INFO,
                          "http_request method=%s route=%s status=%s outcome=%s errorCode=%s requestId=%s durationMs=%d",
                          request.method, route, status, "success" if status < 400 else "failure", code,
                          request_id, int((time.monotonic() - started) * 1000))
            return response
        except Exception as error:
            route = getattr(request.scope.get("route"), "path", "unmatched")
            http_log.error("http_request method=%s route=%s status=500 outcome=failure errorCode=INTERNAL_ERROR errorType=%s requestId=%s durationMs=%d",
                           request.method, route, type(error).__name__, request_id,
                           int((time.monotonic() - started) * 1000))
            raise

    app.add_middleware(RequestBodyLimit)

    class PdfTaskCommand(BaseModel):
        model_config = ConfigDict(extra="forbid")
        schemaVersion: Literal["source-processing-2"]
        jobId: uuid.UUID
        sourceVersionId: uuid.UUID
        attempt: int = Field(ge=1)
        leaseToken: uuid.UUID
        mediaType: Literal["application/pdf"]
        configVersion: int = Field(ge=1)
        configHash: str = Field(pattern=r"^[0-9a-f]{64}$")
        inputHash: str = Field(pattern=r"^[0-9a-f]{64}$")

    @app.post("/internal/v1/pdf-tasks", status_code=202, dependencies=[Depends(auth)])
    def accept_pdf_task(command: PdfTaskCommand):
        try:
            config_response = _java_request(settings,
                f"/internal/v1/source-processing-inputs/{command.jobId}/configuration?attempt={command.attempt}",
                task_token=str(command.leaseToken))
            if config_response.status_code != 200:
                raise HTTPException(409, "PDF_CONFIG_UNAVAILABLE")
            config = config_response.json()
            limits = config["limits"]
            if command.configVersion != config["configVersion"]:
                raise HTTPException(409, "PDF_CONFIG_VERSION_CONFLICT")
            from os import urandom
            secret_key = sha256(settings.data["server"]["serviceToken"].encode()).digest()
            nonce = urandom(12)
            encrypted = AESGCM(secret_key).encrypt(nonce,
                json.dumps({"apiKey": config["mineruApiKey"], "taskToken": str(command.leaseToken)}).encode(),
                str(command.jobId).encode())
            snapshot = {"mineruCredentialsCiphertext": base64.b64encode(nonce + encrypted).decode(),
                        "mineruModelVersion": config["mineruModelVersion"],
                        "limits": limits, "sourceVersionId": str(command.sourceVersionId)}
            view = pdf_store.accept(str(command.jobId), command.attempt, command.inputHash,
                command.configHash, command.configVersion,
                sha256(str(command.leaseToken).encode()).hexdigest(), snapshot)
            return {"jobId": view["jobId"], "attempt": view["attempt"], "state": view["state"]}
        except ExecutionConflict as error:
            raise HTTPException(409, str(error)) from error

    @app.get("/internal/v1/pdf-review-candidates/{job_id}/{attempt}", dependencies=[Depends(auth)])
    def pdf_candidate_result(job_id: uuid.UUID, attempt: int, x_task_token: uuid.UUID = Header()):
        token_hash = __import__("hashlib").sha256(str(x_task_token).encode()).hexdigest()
        result = pdf_store.result(str(job_id), attempt, token_hash)
        if result is None:
            raise HTTPException(404, "PDF_CANDIDATE_NOT_FOUND")
        return result

    @app.get("/internal/v1/pdf-review-candidates/{job_id}/{attempt}/artifacts/{artifact_id}",
             dependencies=[Depends(auth)])
    def pdf_candidate_artifact(job_id: uuid.UUID, attempt: int, artifact_id: uuid.UUID,
                               x_task_token: uuid.UUID = Header()):
        token_hash = __import__("hashlib").sha256(str(x_task_token).encode()).hexdigest()
        artifact = pdf_store.artifact(str(job_id), attempt, str(artifact_id), token_hash)
        if artifact is None:
            raise HTTPException(404, "PDF_ARTIFACT_NOT_FOUND")
        metadata, data = artifact
        from fastapi.responses import Response
        return Response(content=data, media_type=metadata["mediaType"],
                        headers={"Cache-Control": "no-store", "X-Content-Type-Options": "nosniff"})

    @app.post("/internal/v1/source-processing-tasks", dependencies=[Depends(auth)])
    def process_source(command: ProcessingCommand):
        key = (str(command.jobId), command.attempt)
        command_hash = digest(command.model_dump(mode="json"))
        token = str(command.leaseToken)

        def existing(row):
            if row.command_hash != command_hash or row.expires_at <= now():
                raise HTTPException(409, "PROCESSING_TASK_CONFLICT")
            return row.payload | {"leaseToken": token}

        with factory() as db:
            row = db.get(ProcessingResult, key)
            if row is not None:
                return existing(row)
        try:
            result = process_original(command, settings)
        except ProcessingError as error:
            raise HTTPException(error.status, error.code) from error
        result.pop("leaseToken")
        try:
            with factory.begin() as db:
                db.add(ProcessingResult(job_id=key[0], attempt=key[1], command_hash=command_hash,
                                        token_hash=digest(token), payload=result,
                                        expires_at=now() + timedelta(seconds=90)))
        except IntegrityError:
            with factory() as db:
                row = db.get(ProcessingResult, key)
                if row is None:
                    raise
                return existing(row)
        return result | {"leaseToken": token}

    @app.get("/internal/v1/source-processing-tasks/{job_id}/{attempt}/result", dependencies=[Depends(auth)])
    def processing_result(job_id: uuid.UUID, attempt: int, x_task_token: uuid.UUID = Header()):
        token = str(x_task_token)
        with factory() as db:
            row = db.get(ProcessingResult, (str(job_id), attempt))
            if row is None or row.expires_at <= now() or not secrets.compare_digest(row.token_hash, digest(token)):
                raise HTTPException(404, "PROCESSING_RESULT_NOT_FOUND")
            return row.payload | {"leaseToken": token}

    @app.exception_handler(RequestValidationError)
    async def invalid(request, error):
        # FastAPI默认422可能回显输入正文；这里仅回安全错误码。
        request.state.error_code = "INVALID_REQUEST"
        return JSONResponse(status_code=422, content={"code": "INVALID_REQUEST"})

    @app.exception_handler(StarletteHTTPException)
    async def http_error(request, error):
        detail = error.detail if isinstance(error.detail, str) else "HTTP_ERROR"
        code = detail if detail.isupper() and all(c.isalnum() or c == "_" for c in detail) else "HTTP_ERROR"
        request.state.error_code = code
        return JSONResponse(status_code=error.status_code, content={"code": code})

    @app.exception_handler(IndexErrorCode)
    async def failed(request, error):
        request.state.error_code = error.code
        return JSONResponse(status_code=429 if error.code == "BUDGET_EXCEEDED" else (422 if error.code == "EMBEDDING_INPUT_TOO_LARGE" else 503),
                            content={"code": error.code})

    @app.exception_handler(Exception)
    async def unavailable(request, error):
        request.state.error_code = "INDEX_SERVICE_UNAVAILABLE"
        return JSONResponse(status_code=503, content={"code": "INDEX_SERVICE_UNAVAILABLE"})

    @app.get("/internal/v1/capabilities", dependencies=[Depends(auth)])
    def capabilities():
        return {"profile": settings.profile, "blockedReason": settings.blocked,
                "dimensions": settings.data["embedding"]["dimensions"]}

    def find(db, task_id):
        task = db.get(Task, str(task_id))
        if task is None:
            raise HTTPException(404, "TASK_NOT_FOUND")
        return task

    def view(task):
        return {"taskId": task.id, "state": task.state, "failureCode": task.failure_code,
                "buildId": task.build_id, "attempt": task.attempt}

    @app.post("/internal/v1/index-tasks", dependencies=[Depends(auth)], status_code=202)
    def submit(command: Command):
        if command.profile != settings.profile:
            raise HTTPException(409, "PROFILE_CHANGED")
        with factory.begin() as db:
            if db.scalar(select(Cleanup).where(Cleanup.build_id == str(command.buildId))):
                raise HTTPException(409, "BUILD_REVOKED")
            existing = db.scalar(select(Task).where(Task.build_id == str(command.buildId), Task.attempt == command.attempt))
            if existing:
                if existing.input_hash != command.inputHash:
                    raise HTTPException(409, "INPUT_CONFLICT")
                return view(existing)
            if settings.blocked:
                raise IndexErrorCode(settings.blocked)
            if db.scalar(select(func.count()).select_from(Task).where(Task.state.in_(["queued", "running"]))) >= 10:
                raise HTTPException(429, "INDEX_QUEUE_FULL")
            task = Task(id=str(uuid.uuid4()), build_id=str(command.buildId), attempt=command.attempt,
                        input_hash=command.inputHash, payload=command.model_dump(mode="json"), state="queued")
            db.add(task); db.flush()
            return view(task)

    @app.get("/internal/v1/index-tasks/by-build/{build_id}", dependencies=[Depends(auth)])
    def by_build(build_id: uuid.UUID, attempt: int):
        with factory() as db:
            task = db.scalar(select(Task).where(Task.build_id == str(build_id), Task.attempt == attempt))
            if task is None:
                raise HTTPException(404, "TASK_NOT_FOUND")
            return view(task)

    @app.get("/internal/v1/index-tasks/{task_id}", dependencies=[Depends(auth)])
    def status(task_id: uuid.UUID):
        with factory() as db:
            return view(find(db, task_id))

    @app.get("/internal/v1/index-tasks/{task_id}/result", dependencies=[Depends(auth)])
    def result(task_id: uuid.UUID):
        with factory() as db:
            task = find(db, task_id)
            if task.cancelled or task.state != "succeeded":
                raise HTTPException(409, "RESULT_NOT_READY")
            # 当前文本限额内一次返回完整冻结清单，Java按传输上限及hash校验。
            return task.result

    @app.get("/internal/v1/index-tasks/{task_id}/chunks", dependencies=[Depends(auth)])
    def chunks(task_id: uuid.UUID, cursor: int = Query(default=0, ge=0, le=10000)):
        with factory() as db:
            task = find(db, task_id)
            if task.cancelled or task.state != "succeeded":
                raise HTTPException(409, "RESULT_NOT_READY")
            items = task.result["chunks"]
            page = items[cursor:cursor + 1000]
            return {"chunks": page, "manifestHash": task.result["manifestHash"],
                    "nextCursor": cursor + len(page) if cursor + len(page) < len(items) else None}

    @app.post("/internal/v1/index-tasks/{task_id}/cancel", dependencies=[Depends(auth)])
    def cancel(task_id: uuid.UUID):
        with factory.begin() as db:
            task = find(db, task_id)
            task.cancelled, task.state = 1, "cancelled"
            return view(task)

    @app.post("/internal/v1/index-chunks/resolve", dependencies=[Depends(auth)])
    def resolve(command: Resolve):
        with factory() as db:
            task = db.scalar(select(Task).where(Task.build_id == str(command.buildId), Task.attempt == command.attempt))
            if task is None or task.cancelled or task.state != "succeeded":
                raise HTTPException(404, "CHUNK_NOT_FOUND")
            chunks = db.scalars(select(Chunk).where(Chunk.task_id == task.id, Chunk.chunk_id.in_(command.chunkIds))).all()
            if len(chunks) != len(set(command.chunkIds)):
                raise HTTPException(404, "CHUNK_NOT_FOUND")
            parents = {c.payload["parentId"] for c in chunks if c.payload["parentId"]}
            parent_rows = db.scalars(select(Chunk).where(Chunk.task_id == task.id, Chunk.chunk_id.in_(parents))).all()
            return {"chunks": [c.payload for c in chunks], "parents": [c.payload for c in parent_rows]}

    @app.post("/internal/v1/retrievals", dependencies=[Depends(auth)])
    def retrieve(command: Retrieval):
        if not command.query.strip():
            raise HTTPException(422, "EMPTY_QUERY")
        if not command.scopes:
            return {"results": []}
        if command.profile != settings.profile:
            raise HTTPException(409, "PROFILE_CHANGED")
        with factory() as db:
            for scope in command.scopes:
                task = db.scalar(select(Task).where(Task.build_id == str(scope.buildId), Task.attempt == scope.attempt))
                if task is None or task.cancelled or task.state != "succeeded":
                    raise HTTPException(409, "SEARCH_SCOPE_CHANGED")
        def search_vector(vector):
            hits = [hit for scope in command.scopes
                    for hit in vectors.query(str(scope.buildId), scope.attempt, vector, command.topK)]
            return sorted(hits, key=lambda hit: hit["distance"])[:command.topK]

        model = TrackedEmbeddings(embedding, command.owner, str(uuid.uuid4()))
        retrieval = RunnableLambda(model.embed_query) | RunnableLambda(search_vector)
        with tracing_context(enabled=False):
            return {"results": retrieval.invoke(command.query)}

    @app.post("/internal/v1/index-cleanups", dependencies=[Depends(auth)], status_code=202)
    def cleanup(command: CleanupCommand):
        with factory.begin() as db:
            row = db.scalar(select(Cleanup).where(Cleanup.build_id == str(command.buildId)))
            if row is None:
                row = Cleanup(id=str(uuid.uuid4()), build_id=str(command.buildId), fence_until=now() + timedelta(minutes=12))
                db.add(row)
                for task in db.scalars(select(Task).where(Task.build_id == str(command.buildId))):
                    task.cancelled, task.state = 1, "cancelled"
                db.flush()
            return {"cleanupId": row.id, "state": row.state}

    @app.get("/internal/v1/index-cleanups/{cleanup_id}", dependencies=[Depends(auth)])
    def cleanup_status(cleanup_id: uuid.UUID):
        with factory() as db:
            row = db.get(Cleanup, str(cleanup_id))
            if row is None:
                raise HTTPException(404, "CLEANUP_NOT_FOUND")
            return {"cleanupId": row.id, "state": row.state, "failureCode": row.failure_code}
    return app


def main():
    import uvicorn
    parser = argparse.ArgumentParser()
    parser.add_argument("--config", type=Path, required=True)
    args = parser.parse_args()
    settings = Settings.load(args.config)
    logging.getLogger("uvicorn.error").addFilter(UvicornProtocolWarningFilter())
    uvicorn.run(create_app(settings, config_path=args.config), host=settings.data["server"]["host"],
                port=settings.data["server"]["port"], access_log=False)


if __name__ == "__main__":
    main()
