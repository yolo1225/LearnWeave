"""真实MySQL/Chroma集成；供应商和Java输入用可控替身，不冒充真实质量验收。"""
import os
from pathlib import Path
import unittest
import uuid
from datetime import timedelta
import yaml
import httpx
import pymysql
from sqlalchemy import create_engine, URL, select
from sqlalchemy.orm import sessionmaker
from app.config import Settings
from app.db import Base, BudgetLock, Task, Cleanup, Chunk, now
from app.indexing.embedding import Embedding
from app.indexing.vector_store import VectorStore
from app.indexing.worker import Worker


@unittest.skipUnless(os.environ.get("LW_MYSQL_TEST_URL"), "需要隔离MySQL测试环境")
class MysqlChromaTests(unittest.TestCase):
    def setUp(self):
        # 与Java测试相同，仅接受服务器根URL，不允许清理任何传入的业务库。
        from urllib.parse import urlparse
        url = urlparse(os.environ["LW_MYSQL_TEST_URL"].removeprefix("jdbc:"))
        if url.path != "/":
            raise ValueError("必须提供服务器根URL")
        self.database = "lw_ai_test_" + uuid.uuid4().hex
        self.admin = pymysql.connect(host=url.hostname, port=url.port or 3306,
            user=os.environ["LW_MYSQL_TEST_USER"], password=os.environ["LW_MYSQL_TEST_PASSWORD"], autocommit=True)
        with self.admin.cursor() as cursor:
            cursor.execute(f"CREATE DATABASE `{self.database}` CHARACTER SET utf8mb4")
        self.engine = create_engine(URL.create("mysql+pymysql", host=url.hostname, port=url.port or 3306,
            username=os.environ["LW_MYSQL_TEST_USER"], password=os.environ["LW_MYSQL_TEST_PASSWORD"], database=self.database))
        # 用真实Alembic冻结迁移建表，不只测试运行时metadata.create_all。
        import argparse
        import tempfile
        from alembic.config import Config
        from alembic import command
        migration_data = yaml.safe_load(Path("config/application.example.yaml").read_text(encoding="utf-8"))
        migration_data["server"]["serviceToken"] = "s" * 40
        migration_data["mysql"].update(host=url.hostname, port=url.port or 3306, database=self.database,
            username=os.environ["LW_MYSQL_TEST_USER"], password=os.environ["LW_MYSQL_TEST_PASSWORD"])
        with tempfile.NamedTemporaryFile(suffix=".yaml", delete=False) as temporary:
            config_path = Path(temporary.name)
        try:
            config_path.write_text(yaml.safe_dump(migration_data), encoding="utf-8")
            cfg = Config("alembic.ini")
            cfg.cmd_opts = argparse.Namespace(x=["config=" + str(config_path)])
            command.upgrade(cfg, "head")
            command.downgrade(cfg, "base")
            command.upgrade(cfg, "head")
        finally:
            config_path.unlink()

        self.factory = sessionmaker(self.engine, expire_on_commit=False)

    def tearDown(self):
        self.engine.dispose()
        if not self.database.startswith("lw_ai_test_"):
            raise ValueError("拒绝清理非测试库")
        with self.admin.cursor() as cursor:
            cursor.execute(f"DROP DATABASE `{self.database}`")
        self.admin.close()

    def test_build_query_recovery_and_cleanup(self):
        config = yaml.safe_load(Path("config/application.example.yaml").read_text(encoding="utf-8"))
        config["server"]["serviceToken"] = "s" * 40
        config["embedding"].update(model="synthetic", apiKey="not-a-real-key", dimensions=3,
            externalProcessingAllowed=True)
        settings = Settings(config)
        vectors = VectorStore(config["chroma"])
        provider = httpx.MockTransport(lambda request: httpx.Response(200, json={
            "data": [{"index": 0, "embedding": [1, 0, 0]}], "usage": {"total_tokens": 2}}))
        worker = Worker(settings, self.factory, vectors, Embedding(settings, self.factory, provider))
        body = {"owner": "test-owner", "parsingRevisionId": str(uuid.uuid4()), "format": "txt", "blocks": [
            {"blockId": "b", "startCodePoint": 0, "endCodePoint": 4, "text": "JOIN"}]}
        worker.input = lambda task: body
        task_id, build_id = str(uuid.uuid4()), str(uuid.uuid4())
        try:
            with self.factory.begin() as db:
                db.add(Task(id=task_id, build_id=build_id, attempt=1, input_hash="a"*64, payload={}, state="queued"))
            self.assertTrue(worker.run_once())
            with self.factory() as db:
                task = db.get(Task, task_id)
                self.assertEqual(task.state, "succeeded")
                child = next(c.payload for c in db.scalars(select(Chunk)) if c.payload["kind"] == "child")
                self.assertNotIn("text", child)
            hits = vectors.query(build_id, 1, [1, 0, 0], 5)
            self.assertEqual(hits[0]["chunkId"], child["chunkId"])
            with self.factory.begin() as db:
                db.get(Task, task_id).cancelled = 1
                db.add(Cleanup(id=str(uuid.uuid4()), build_id=build_id, fence_until=now()-timedelta(seconds=1)))
            worker.clean_once()
            with self.factory() as db:
                self.assertEqual(db.scalar(select(Cleanup)).state, "succeeded")
                self.assertEqual(db.scalars(select(Chunk)).all(), [])
                self.assertIsNone(db.get(Task, task_id).result)
        finally:
            vectors.delete(build_id, 1)


if __name__ == "__main__":
    unittest.main()
