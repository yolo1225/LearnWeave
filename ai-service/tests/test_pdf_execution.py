import unittest
import uuid
import json
from hashlib import sha256
from unittest.mock import patch, Mock

from sqlalchemy import create_engine
from sqlalchemy.orm import sessionmaker
from sqlalchemy.pool import StaticPool
from fastapi.testclient import TestClient
from app.db import Base, PdfArtifact, PdfExecution
from app.pdf_execution import ExecutionConflict, PdfExecutionStore
from app.config import Settings
from app.main import create_app
from app.pdf_candidate import PdfLimits
from app.pdf_execution import process_pdf_once
from cryptography.hazmat.primitives.ciphers.aead import AESGCM
import base64
import yaml
from pathlib import Path


class PdfExecutionTests(unittest.TestCase):
    def setUp(self):
        self.engine = create_engine("sqlite://", connect_args={"check_same_thread": False}, poolclass=StaticPool)
        Base.metadata.create_all(self.engine)
        self.factory = sessionmaker(self.engine)
        self.store = PdfExecutionStore(self.factory)
        self.job = str(uuid.uuid4())

    def tearDown(self):
        self.engine.dispose()

    def accept(self):
        return self.store.accept(self.job, 1, "a" * 64, "b" * 64, 7, "c" * 64,
                                 {"mineruApiKey": "not-real"})

    def claim(self):
        from app.db import PdfExecution
        with self.factory.begin() as db:
            row = db.get(PdfExecution, (self.job, 1))
            row.ready_at_epoch = 0
        return self.store.claim()

    def test_replayed_identity_is_safe_but_changed_configuration_conflicts(self):
        self.assertEqual(self.accept(), self.accept())
        with self.assertRaisesRegex(ExecutionConflict, "PDF_ATTEMPT_CONFLICT"):
            self.store.accept(self.job, 1, "a" * 64, "b" * 64, 8)

    def test_only_one_executor_crosses_submission_boundary(self):
        self.accept()
        task = self.claim()
        token = task["workerToken"]
        self.assertTrue(self.store.begin_submission(self.job, 1, token))
        self.assertFalse(self.store.begin_submission(self.job, 1, token))

    def test_batch_survives_new_store_and_cannot_be_overwritten(self):
        self.accept()
        task = self.claim(); token = task["workerToken"]
        self.store.begin_submission(self.job, 1, token)
        self.store.record_batch(self.job, 1, "supplier-batch", token)
        restarted = PdfExecutionStore(self.factory)
        self.assertEqual(restarted.get(self.job, 1)["batchId"], "supplier-batch")
        with self.assertRaisesRegex(ExecutionConflict, "PDF_CHECKPOINT_CONFLICT"):
            restarted.record_batch(self.job, 1, "different-batch", token)

    def test_unknown_submission_cannot_be_automatically_repeated(self):
        self.accept()
        task = self.claim(); token = task["workerToken"]
        self.store.begin_submission(self.job, 1, token)
        self.store.unknown(self.job, 1, token)
        self.assertEqual(self.store.get(self.job, 1)["state"], "submission_unknown")
        self.assertIsNone(self.claim())
        self.assertEqual(self.store.accept(self.job, 2, "a" * 64, "b" * 64, 7)["state"], "accepted")

    def test_supplier_deadline_is_persisted_and_claimed_as_timeout(self):
        self.store.accept(self.job, 1, "a" * 64, "b" * 64, 7, "c" * 64,
            {"limits": {"supplierTimeoutSeconds": 60}})
        with self.factory.begin() as db:
            row = db.get(PdfExecution, (self.job, 1))
            row.supplier_deadline_epoch = 0
            row.ready_at_epoch = 0
        task = self.store.claim()
        self.assertTrue(task["timedOut"])
        self.store.fail(self.job, 1, task["workerToken"], "MINERU_SUPPLIER_TIMEOUT")
        self.assertEqual(self.store.get(self.job, 1)["failureCode"], "MINERU_SUPPLIER_TIMEOUT")

    def test_completed_transfer_purges_private_payload_and_image_bytes_from_python_store(self):
        self.store.accept(self.job, 1, "a" * 64, "b" * 64, 7, "c" * 64,
            {"mineruCredentialsCiphertext": "secret-ciphertext"})
        task = self.claim(); token = task["workerToken"]
        self.store.begin_submission(self.job, 1, token)
        self.store.record_batch(self.job, 1, "supplier-batch", token)
        self.store.save_artifact(self.job, 1, "artifact-1", {"mediaType":"image/png"},
            b"image-bytes", 100, 100)
        self.store.complete_review_transfer(self.job, 1, token,
            {"schemaVersion":"source-processing-2", "pages":[{}], "blocks":[{}], "text":"private text"})
        with self.factory() as db:
            row = db.get(PdfExecution, (self.job, 1))
            self.assertEqual(row.state, "awaiting_review")
            self.assertIsNone(row.config_payload)
            self.assertNotIn("private text", json.dumps(row.payload))
            self.assertIsNone(db.get(PdfArtifact, (self.job, 1, "artifact-1")))

    def test_per_task_derived_byte_limit_rejects_second_image(self):
        self.store.accept(self.job, 1, "a" * 64, "b" * 64, 7, "c" * 64)
        task = self.claim(); token = task["workerToken"]
        self.store.begin_submission(self.job, 1, token)
        self.store.record_batch(self.job, 1, "supplier-batch", token)
        limits = PdfLimits(maxInputBytes=1000,maxPages=3,maxArchiveBytes=2000,maxUncompressedBytes=3000,
            maxArchiveEntries=10,maxJsonBytes=2000,maxBlocks=10,maxTextCodePoints=100,maxImages=2,
            maxImageBytes=100,maxImagePixels=10000,maxDerivedBytes=10,maxTableRows=10,
            maxTableColumns=10,maxTableCells=20,supplierTimeoutSeconds=60)
        self.store.save_artifact(self.job, 1, "artifact-1", {"mediaType":"image/png"}, b"123456", 100, 10)
        with self.assertRaisesRegex(ExecutionConflict, "PDF_RESOURCE_LIMIT"):
            self.store.save_artifact(self.job, 1, "artifact-2", {"mediaType":"image/png"}, b"abcdef", 100,
                limits.maxDerivedBytes-6)

    def test_authenticated_accept_encrypts_provider_secret_and_pipeline_persists_review_candidate(self):
        data=yaml.safe_load(Path("config/application.example.yaml").read_text(encoding="utf-8"))
        data["server"]["serviceToken"]="s"*40
        settings=Settings(data)
        limits=PdfLimits(maxInputBytes=1000,maxPages=3,maxArchiveBytes=2000,maxUncompressedBytes=3000,
            maxArchiveEntries=10,maxJsonBytes=2000,maxBlocks=10,maxTextCodePoints=100,maxImages=2,
            maxImageBytes=100,maxImagePixels=10000,maxDerivedBytes=200,maxTableRows=10,
            maxTableColumns=10,maxTableCells=20,supplierTimeoutSeconds=60).model_dump()
        original=b"%PDF-1.7 synthetic"
        lease=str(uuid.uuid4()); source=str(uuid.uuid4()); job=str(uuid.uuid4())
        command={"schemaVersion":"source-processing-2","jobId":job,"sourceVersionId":source,
            "attempt":1,"leaseToken":lease,"mediaType":"application/pdf","configVersion":7,
            "configHash":"a"*64,"inputHash":sha256(original).hexdigest()}
        java_config={"configVersion":7,"mineruModelVersion":"vlm","mineruApiKey":"never-store-this-key","limits":limits}
        java_request=Mock()
        java_request.status_code=200; java_request.json.return_value=java_config
        with patch("app.main._java_request",return_value=java_request):
            app=create_app(settings,factory=self.factory,vectors=Mock(),run_worker=False)
            with TestClient(app) as client:
                response=client.post("/internal/v1/pdf-tasks",json=command,
                    headers={"Authorization":"Bearer "+"s"*40})
        self.assertEqual(response.status_code,202)
        with self.factory() as db:
            row=db.get(PdfExecution,(job,1))
            self.assertNotIn("never-store-this-key",json.dumps(row.config_payload))
            ciphertext=base64.b64decode(row.config_payload["mineruCredentialsCiphertext"])
            plaintext=AESGCM(sha256(("s"*40).encode()).digest()).decrypt(ciphertext[:12],ciphertext[12:],job.encode())
            self.assertEqual(json.loads(plaintext)["apiKey"],"never-store-this-key")
            row.ready_at_epoch=0
            db.commit()
        captured=[]
        candidate={"state":"done","batchId":"batch-1","contentListPath":"doc/a_content_list.json",
            "artifacts":{},"blocks":[{"type":"text","page_idx":0,"text":"SQL文"}]}
        def java_call(settings_arg,path,**kwargs):
            captured.append((path,kwargs))
            result=Mock()
            if path.endswith("/pdf?attempt=1"):
                result.status_code=200;result.content=original
            else:
                result.status_code=202;result.content=b""
            return result
        def submit_stub(path, token, model_version, **kwargs):
            kwargs["on_batch_created"]("batch-1")
            return candidate
        with patch("app.pdf_execution._java_request",side_effect=java_call), \
             patch("app.mineru_client.submit_pdf",side_effect=submit_stub):
            self.assertTrue(process_pdf_once(settings,self.factory))
        self.assertTrue(any(path.endswith("/pdf-review-candidates/"+job+"/1") for path,_ in captured), captured)
        with self.factory() as db:
            row=db.get(PdfExecution,(job,1))
            self.assertEqual(row.state,"awaiting_review")
            self.assertEqual(row.payload["pageCount"],1)
            self.assertEqual(row.payload["blockCount"],1)
            self.assertIsNone(row.config_payload)
            self.assertNotIn("never-store-this-key",json.dumps(row.payload))
            self.assertIsNone(self.store.result(job,1,sha256(lease.encode()).hexdigest()))
