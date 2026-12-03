from datetime import timedelta
import time
import uuid
import httpx
import logging
import re
from sqlalchemy import select, update, delete
from app.db import Task, Chunk, Batch, Cleanup, now
from app.config import digest
from app.indexing.chunking import build_chunks
from app.indexing.embedding import IndexErrorCode, TrackedEmbeddings

task_log = logging.getLogger("learnweave.index_task")


class Worker:
    def __init__(self, settings, sessions, vectors, embedding):
        self.settings, self.sessions = settings, sessions
        self.vectors, self.embedding = vectors, embedding

    def input(self, task):
        p = task.payload
        request_id = str(uuid.uuid4())
        with httpx.Client(timeout=10, follow_redirects=False) as client:
            response = client.get(self.settings.data["java"]["baseUrl"].rstrip("/") +
                                  f"/internal/v1/index-inputs/{task.build_id}",
                                  params={"attempt": task.attempt},
                                  headers={"Authorization": "Bearer " + self.settings.data["server"]["serviceToken"],
                                           "X-Task-Token": p["leaseToken"],
                                           "X-Request-Id": request_id})
        if response.status_code != 200 or len(response.content) > 8 * 1024 * 1024:
            request_id = response.headers.get("X-Request-Id", request_id)
            task_log.warning(
                "index_task_input outcome=failure errorCode=INPUT_REVOKED_OR_UNAVAILABLE "
                "httpStatus=%d requestId=%s",
                response.status_code,
                request_id if re.fullmatch(r"[A-Za-z0-9._-]{1,128}", request_id) else "invalid",
            )
            raise IndexErrorCode("INPUT_REVOKED_OR_UNAVAILABLE")
        body = response.json()
        if body["inputHash"] != task.input_hash or body["profile"] != self.settings.profile:
            raise IndexErrorCode("INPUT_CHANGED")
        return body

    def fence(self, task_id, token):
        with self.sessions.begin() as db:
            updated = db.execute(update(Task).where(Task.id == task_id, Task.worker_token == token,
                                 Task.cancelled == 0, Task.state == "running",
                                 Task.lease_until > now()).values(lease_until=now() + timedelta(seconds=90)))
            if updated.rowcount != 1:
                raise IndexErrorCode("TASK_REVOKED")

    def run_once(self):
        token = str(uuid.uuid4())
        with self.sessions.begin() as db:
            task = db.scalar(select(Task).where(Task.cancelled == 0,
                             (Task.state == "queued") | ((Task.state == "running") & (Task.lease_until < now())))
                             .order_by(Task.updated_at).with_for_update(skip_locked=True).limit(1))
            if task is None:
                return False
            task.state, task.worker_token = "running", token
            task.lease_until = now() + timedelta(seconds=90)
        stage = "load_input"
        try:
            started = time.monotonic()
            body = self.input(task)
            stage = "chunk"
            text, chunks = build_chunks(body["blocks"], body["parsingRevisionId"], body["format"],
                                        self.settings.data["chunking"], self.settings.profile)
            children = [c for c in chunks if c["kind"] == "child"]
            with self.sessions.begin() as db:
                current = db.get(Task, task.id, with_for_update=True)
                if current.worker_token != token or current.cancelled:
                    raise IndexErrorCode("TASK_REVOKED")
                for chunk in chunks:
                    if db.get(Chunk, (task.id, chunk["chunkId"])) is None:
                        db.add(Chunk(task_id=task.id, chunk_id=chunk["chunkId"], payload=chunk))
            size = min(10, self.settings.data["embedding"]["batchSize"])
            for ordinal, offset in enumerate(range(0, len(children), size)):
                if time.monotonic() - started > 540:
                    raise IndexErrorCode("TASK_TIMEOUT")
                self.fence(task.id, token)
                self.input(task)  # 每批再次查Java当前租约与撤销根，正文不写日志/磁盘。
                part = children[offset:offset + size]
                with self.sessions.begin() as db:
                    batch = db.get(Batch, (task.id, ordinal))
                    if batch is None:
                        batch = Batch(task_id=task.id, ordinal=ordinal)
                        db.add(batch)
                if batch.written:
                    continue
                if batch.vectors is None:
                    stage = "embedding"
                    model = TrackedEmbeddings(self.embedding, body["owner"], f"{task.id}:{ordinal}")
                    vectors = model.embed_documents([
                        text[chunk["startCodePoint"]:chunk["endCodePoint"]] for chunk in part
                    ])
                    self.fence(task.id, token)
                    with self.sessions.begin() as db:
                        db.get(Batch, (task.id, ordinal)).vectors = vectors
                else:
                    vectors = batch.vectors
                self.vectors.write(task.build_id, task.attempt, part, vectors)
                stage = "vector_write"
                self.fence(task.id, token)
                with self.sessions.begin() as db:
                    row = db.get(Batch, (task.id, ordinal))
                    row.written, row.vectors = 1, None
            self.input(task)
            stage = "publish_result"
            self.fence(task.id, token)
            with self.sessions.begin() as db:
                current = db.get(Task, task.id, with_for_update=True)
                if current.worker_token != token or current.cancelled:
                    raise IndexErrorCode("TASK_REVOKED")
                current.result = {"schemaVersion": "source-index-1", "manifestHash": digest(chunks), "chunkCount": len(children),
                                  "profile": self.settings.profile, "chunks": chunks,
                                  "physicalIndexRef": self.vectors.name(task.build_id, task.attempt)}
                current.state, current.payload = "succeeded", {"profile": self.settings.profile}
            task_log.info("index_task_result outcome=success stage=complete chunkCount=%d", len(children))
        except Exception as error:
            code = error.code if isinstance(error, IndexErrorCode) else "INDEX_EXECUTION_FAILED"
            with self.sessions.begin() as db:
                current = db.get(Task, task.id)
                if current.worker_token == token and not current.cancelled:
                    current.state = "failed"
                    current.failure_code = code
            task_log.warning("index_task_result outcome=failure stage=%s errorCode=%s", stage, code)
        return True

    def clean_once(self):
        with self.sessions() as db:
            cleanup = db.scalar(select(Cleanup).where(Cleanup.state != "succeeded", Cleanup.next_check <= now()).limit(1))
            if cleanup is None:
                return
            tasks = db.scalars(select(Task).where(Task.build_id == cleanup.build_id)).all()
        try:
            for task in tasks:
                self.vectors.delete(task.build_id, task.attempt)
            with self.sessions.begin() as db:
                for task in tasks:
                    db.execute(delete(Chunk).where(Chunk.task_id == task.id))
                    db.execute(delete(Batch).where(Batch.task_id == task.id))
                    row = db.get(Task, task.id)
                    row.payload, row.result = {}, None
                row = db.get(Cleanup, cleanup.id)
                # 迟到写入可持续至硬期限；期限前重复擦除，不能提前结清。
                row.state = "succeeded" if now() >= row.fence_until else "queued"
                row.next_check = now() + timedelta(seconds=30)
                row.failure_code = None
        except Exception:
            with self.sessions.begin() as db:
                row = db.get(Cleanup, cleanup.id)
                row.state, row.failure_code = "blocked", "INDEX_CLEANUP_UNAVAILABLE"
                row.next_check = now() + timedelta(seconds=30)
