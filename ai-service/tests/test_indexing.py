from pathlib import Path
from hashlib import sha256
import unittest
from unittest.mock import patch
import uuid
import tempfile
import httpx
import yaml
from fastapi.testclient import TestClient
from sqlalchemy import create_engine, select
from sqlalchemy.orm import sessionmaker
from sqlalchemy.pool import StaticPool
from app.config import Settings
from app.db import Base, BudgetLock, Call
from app.indexing.chunking import build_chunks, token_bound
from app.indexing.embedding import Embedding, IndexErrorCode
from app.main import create_app
from app.source_processing import process_original


def settings():
    data = yaml.safe_load(Path("config/application.example.yaml").read_text(encoding="utf-8"))
    data["server"]["serviceToken"] = "s" * 40
    return Settings(data)


def factory():
    # SQLite只用于单元替身；真实集成测试另用随机隔离MySQL库。
    engine = create_engine("sqlite://", connect_args={"check_same_thread": False}, poolclass=StaticPool)
    Base.metadata.create_all(engine)
    maker = sessionmaker(engine, expire_on_commit=False)
    with maker.begin() as db:
        db.add(BudgetLock(id=1))
    return maker


class StructureTests(unittest.TestCase):
    def chunks(self, text, cut=None):
        cut = cut or len(text)
        blocks = [{"blockId": "a", "startCodePoint": 0, "endCodePoint": cut, "text": text[:cut]}]
        if cut < len(text):
            blocks.append({"blockId": "b", "startCodePoint": cut, "endCodePoint": len(text), "text": text[cut:]})
        return build_chunks(blocks, "r", "md", settings().data["chunking"], "hash")

    def test_cross_storage_boundary_and_emoji(self):
        text = "# JOIN\n\n解释😀\n\n```sql\nSELECT * FROM a LEFT JOIN b ON a.id=b.id;\n```\n\n结果说明。"
        full, chunks = self.chunks(text, 30)
        code = next(c for c in chunks if c["unitKind"] == "fence" and c["kind"] == "child")
        self.assertEqual(len(code["blockSpans"]), 2)
        self.assertFalse(code["boundaryTruncated"])
        self.assertEqual(full, text)
        self.assertEqual(chunks, self.chunks(text, 30)[1])

    def test_heading_boundary_and_long_atom(self):
        text = "# A\n\n" + "😀" * 900 + "\n\n# B\n\n第二节。"
        full, chunks = self.chunks(text)
        for child in [c for c in chunks if c["kind"] == "child"]:
            self.assertLessEqual(token_bound(full[child["startCodePoint"]:child["endCodePoint"]]), 768)
            parent = next(c for c in chunks if c["chunkId"] == child["parentId"])
            self.assertEqual(parent["sectionPath"], child["sectionPath"])
        self.assertTrue(any(c["boundaryTruncated"] for c in chunks))

    def test_invalid_storage_range(self):
        with self.assertRaises(ValueError):
            build_chunks([{"blockId": "a", "startCodePoint": 1, "endCodePoint": 2, "text": "a"}], "r", "txt", settings().data["chunking"], "h")


class EmbeddingTests(unittest.TestCase):
    def setUp(self):
        self.settings, self.factory = settings(), factory()
        self.settings.data["embedding"].update(model="test-model", apiKey="never-log-this", dimensions=3,
            externalProcessingAllowed=True)

    def test_config_missing_never_calls_provider(self):
        self.settings.data["embedding"]["model"] = ""
        called = []
        with self.assertRaises(IndexErrorCode):
            Embedding(self.settings, self.factory, httpx.MockTransport(lambda r: called.append(r))).encode(["test"], "owner", "ref")
        self.assertEqual(called, [])

    def test_reorders_and_records_usage_without_price(self):
        def provider(request):
            self.assertEqual(request.url.path, "/compatible-mode/v1/embeddings")
            return httpx.Response(200, json={"data": [{"index": 1, "embedding": [0, 1, 0]},
                {"index": 0, "embedding": [1, 0, 0]}], "usage": {"total_tokens": 2}})
        actual = Embedding(self.settings, self.factory, httpx.MockTransport(provider)).encode(["a", "b"], "owner", "ref")
        self.assertEqual(actual[0], [1, 0, 0])
        with self.factory() as db:
            call = db.scalar(select(Call))
            self.assertEqual(call.state, "usage_recorded")
            self.assertIsNone(call.price)
            self.assertIsNone(call.reserved)
            self.assertIsNone(call.charged)
            self.assertEqual(call.tokens, 2)

    def test_unknown_usage_does_not_invent_cost(self):
        provider = httpx.MockTransport(lambda r: httpx.Response(200, json={"data": [{"index": 0, "embedding": [1, 0, 0]}]}))
        Embedding(self.settings, self.factory, provider).encode(["x"], "owner", "ref")
        with self.factory() as db:
            call = db.scalar(select(Call))
            self.assertIsNone(call.charged)
            self.assertEqual(call.state, "unknown")

    def test_invalid_vector_is_rejected(self):
        provider = httpx.MockTransport(lambda r: httpx.Response(200, json={"data": [{"index": 0, "embedding": [0, 0, 0]}]}))
        with self.assertRaises(IndexErrorCode):
            Embedding(self.settings, self.factory, provider).encode(["x"], "owner", "ref")


class HttpTests(unittest.TestCase):
    def test_source_processing_validates_original_and_recovers_lost_response(self):
        raw = "\ufeff# SQL\r\n\r\n```sql\rSELECT '😀';\r\n```\r\n".encode("utf-8")
        command = {"schemaVersion": "source-processing-1", "jobId": str(uuid.uuid4()),
                   "sourceVersionId": str(uuid.uuid4()), "attempt": 1, "leaseToken": str(uuid.uuid4()),
                   "mediaType": "text/markdown", "processorVersion": "langchain-text-1",
                   "configHash": "a" * 64, "inputHash": sha256(raw).hexdigest(), "byteSize": len(raw)}
        path = "/internal/v1/source-processing-tasks"
        calls = []

        def original(request):
            calls.append(request)
            self.assertTrue(request.url.path.endswith(command["jobId"]))
            self.assertEqual(request.url.params["attempt"], "1")
            self.assertEqual(request.headers["X-Task-Token"], command["leaseToken"])
            return httpx.Response(200, content=raw)

        def execute(request, settings):
            return process_original(request, settings, httpx.MockTransport(original))

        headers = {"Authorization": "Bearer " + self.settings.data["server"]["serviceToken"]}
        with patch("app.main.process_original", side_effect=execute):
            first = self.client.post(path, json=command, headers=headers)
            self.assertEqual(first.status_code, 200)
            self.assertEqual(self.client.post(path, json=command, headers=headers).json(), first.json())
            changed = self.client.post(path, json=command | {"configHash": "b" * 64}, headers=headers)
            self.assertEqual(changed.status_code, 409)
        self.assertEqual(len(calls), 1)
        text = "# SQL\n\n```sql\nSELECT '😀';\n```\n"
        self.assertEqual(first.json()["blocks"][0]["text"], text)
        self.assertEqual(first.json()["blocks"][0]["locator"]["endCodePoint"], len(text))
        result_path = f"{path}/{command['jobId']}/1/result"
        self.assertEqual(self.client.get(result_path, headers=headers | {
            "X-Task-Token": str(uuid.uuid4())}).status_code, 404)
        self.assertEqual(self.client.get(result_path, headers=headers | {
            "X-Task-Token": command["leaseToken"]}).json(), first.json())

    def setUp(self):
        self.settings, self.factory = settings(), factory()
        self.client = TestClient(create_app(self.settings, self.factory, vectors=object(), run_worker=False))
        self.headers = {"Authorization": "Bearer " + "s" * 40}

    def test_auth_and_safe_validation(self):
        self.assertEqual(self.client.get("/internal/v1/capabilities").status_code, 401)
        response = self.client.post("/internal/v1/retrievals", headers=self.headers, json={"query": "PRIVATE_QUERY"})
        self.assertEqual(response.status_code, 422)
        self.assertNotIn("PRIVATE_QUERY", response.text)
        self.assertEqual(self.client.get("/internal/v1/capabilities", headers=self.headers).json()["blockedReason"], "EMBEDDING_NOT_CONFIGURED")

    def test_request_body_limit_does_not_echo_input(self):
        response = self.client.post("/internal/v1/index-tasks", headers=self.headers,
                                    content=b"x" * (2 * 1024 * 1024 + 1))
        self.assertEqual(response.status_code, 413)
        self.assertLess(len(response.content), 100)

    def test_idempotency_and_cleanup_tombstone(self):
        self.settings.data["embedding"].update(model="test", apiKey="test", externalProcessingAllowed=True)
        command = {"buildId": str(uuid.uuid4()), "attempt": 1, "inputHash": "a" * 64,
                   "profile": self.settings.profile, "leaseToken": str(uuid.uuid4())}
        first = self.client.post("/internal/v1/index-tasks", headers=self.headers, json=command)
        self.assertEqual(first.status_code, 202)
        second = self.client.post("/internal/v1/index-tasks", headers=self.headers, json=command)
        self.assertEqual(first.json()["taskId"], second.json()["taskId"])
        self.assertEqual(self.client.post("/internal/v1/index-tasks", headers=self.headers, json=command | {"inputHash": "b" * 64}).status_code, 409)
        self.client.post("/internal/v1/index-cleanups", headers=self.headers, json={"buildId": command["buildId"]})
        self.assertEqual(self.client.post("/internal/v1/index-tasks", headers=self.headers, json=command).status_code, 409)


class WorkerTests(unittest.TestCase):
    def test_java_input_failure_logs_status_and_request_id_without_response_body(self):
        import logging
        from types import SimpleNamespace
        from unittest.mock import patch
        from app.indexing.worker import Worker

        settings_obj = settings()
        worker = Worker(settings_obj, None, None, None)
        task = SimpleNamespace(build_id=str(uuid.uuid4()), attempt=1,
                               payload={"leaseToken": "task-secret"})
        response = httpx.Response(401, headers={"X-Request-Id": "java-request-123"},
                                  text='{"code":"SERVICE_AUTH_REQUIRED","detail":"private"}')
        with patch("app.indexing.worker.httpx.Client") as client_type:
            client_type.return_value.__enter__.return_value.get.return_value = response
            with self.assertLogs("learnweave.index_task", level="WARNING") as captured:
                with self.assertRaises(IndexErrorCode):
                    worker.input(task)

        request_headers = client_type.return_value.__enter__.return_value.get.call_args.kwargs["headers"]
        self.assertRegex(request_headers["X-Request-Id"], r"^[0-9a-f-]{36}$")
        self.assertEqual(request_headers["X-Task-Token"], "task-secret")
        self.assertIn("httpStatus=401", captured.output[0])
        self.assertIn("requestId=java-request-123", captured.output[0])
        self.assertNotIn("task-secret", captured.output[0])
        self.assertNotIn("private", captured.output[0])

    def test_partial_vector_write_reuses_saved_batch_and_cleanup_fences(self):
        from datetime import timedelta
        from app.db import Task, Batch, Chunk, Cleanup, now
        from app.indexing.worker import Worker
        settings_obj, sessions = settings(), factory()
        settings_obj.data["embedding"].update(model="test", apiKey="test", dimensions=3,
            externalProcessingAllowed=True)
        calls = []
        def provider(request):
            import json
            texts = json.loads(request.content)["input"]
            calls.append(len(texts))
            return httpx.Response(200, json={"data": [{"index": i, "embedding": [1, 0, 0]} for i in range(len(texts))]})
        class Vectors:
            failed = False
            deleted = 0
            def write(self, *args):
                if not self.failed:
                    self.failed = True
                    raise RuntimeError("模拟写入响应丢失")
            def name(self, build, attempt): return "test-index"
            def delete(self, *args): self.deleted += 1
        vectors = Vectors()
        worker = Worker(settings_obj, sessions, vectors, Embedding(settings_obj, sessions, httpx.MockTransport(provider)))
        body = {"inputHash": "a" * 64, "profile": settings_obj.profile, "owner": "owner",
                "parsingRevisionId": "revision", "format": "txt", "blocks": [
                {"blockId": "b", "startCodePoint": 0, "endCodePoint": 4, "text": "JOIN"}]}
        worker.input = lambda task: body
        task_id, build_id = str(uuid.uuid4()), str(uuid.uuid4())
        with sessions.begin() as db:
            db.add(Task(id=task_id, build_id=build_id, attempt=1, input_hash="a" * 64, payload={}, state="queued"))
        worker.run_once()
        with sessions.begin() as db:
            self.assertEqual(db.get(Task, task_id).state, "failed")
            db.get(Task, task_id).state = "queued"
        worker.run_once()
        self.assertEqual(len(calls), 1)
        with sessions.begin() as db:
            self.assertEqual(db.get(Task, task_id).state, "succeeded")
            db.get(Task, task_id).cancelled = 1
            db.add(Cleanup(id=str(uuid.uuid4()), build_id=build_id, fence_until=now() - timedelta(seconds=1)))
        worker.clean_once()
        with sessions() as db:
            self.assertEqual(db.scalar(select(Cleanup)).state, "succeeded")
            self.assertEqual(db.scalars(select(Chunk)).all(), [])
            self.assertIsNone(db.get(Task, task_id).result)
        self.assertEqual(vectors.deleted, 1)


if __name__ == "__main__":
    unittest.main()


class ChromaPathTests(unittest.TestCase):
    def test_relative_data_directory_uses_service_root(self):
        from app.indexing.chroma_client import load_chroma_config
        with tempfile.TemporaryDirectory() as temporary:
            root = Path(temporary)
            config_dir = root / "config"
            config_dir.mkdir()
            path = config_dir / "application-local.yaml"
            path.write_text(yaml.safe_dump({"chroma": {
                "host": "127.0.0.1", "port": 8002, "ssl": False,
                "dataDirectory": ".local/chroma/data"}}), encoding="utf-8")
            self.assertEqual(load_chroma_config(path).data_directory,
                             (root / ".local/chroma/data").resolve())
