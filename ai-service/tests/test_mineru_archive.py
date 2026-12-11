import io
import json
import unittest
from pathlib import Path
from zipfile import ZipFile

from app.mineru_archive import ArchiveError, read_candidate
from app.mineru_client import MinerUError, submit_pdf
import httpx
import tempfile


class MinerUArchiveTests(unittest.TestCase):
    def package(self, entries):
        data = io.BytesIO()
        with ZipFile(data, "w") as archive:
            for name, value in entries.items():
                archive.writestr(name, value)
        data.seek(0)
        return data

    def read(self, entries, **limits):
        return read_candidate(self.package(entries), **({
            "max_entries": 10, "max_uncompressed_bytes": 4096,
            "max_json_bytes": 2048} | limits))

    def test_nested_image_reference_is_preserved(self):
        blocks = [{"type": "image", "page_idx": 0, "img_path": "images/1.jpg"}]
        result = self.read({"doc/a_content_list.json": json.dumps(blocks),
                            "doc/images/1.jpg": b"candidate-image"})
        self.assertEqual(result["blocks"], blocks)

    def test_missing_artifact_rejects_whole_candidate(self):
        with self.assertRaisesRegex(ArchiveError, "MISSING_PDF_ARTIFACT"):
            self.read({"a_content_list.json": json.dumps([
                {"type": "image", "page_idx": 0, "img_path": "missing.jpg"}])})

    def test_traversal_is_rejected_even_for_unused_entries(self):
        with self.assertRaisesRegex(ArchiveError, "INVALID_PDF_ARCHIVE"):
            self.read({"../outside": "x"})

    def test_budget_is_enforced_before_reading_content(self):
        with self.assertRaisesRegex(ArchiveError, "PDF_ARCHIVE_TOO_LARGE"):
            self.read({"large": "x" * 100}, max_uncompressed_bytes=10)

    def test_boolean_page_number_is_not_an_integer_page(self):
        with self.assertRaisesRegex(ArchiveError, "INVALID_PDF_CONTENT_LIST"):
            self.read({"a_content_list.json": json.dumps([
                {"type": "text", "page_idx": True, "text": "x"}])})

    def test_public_api_uploads_complete_pdf_and_returns_checked_candidate(self):
        package = self.package({"doc_content_list.json": json.dumps([
            {"type": "text", "page_idx": 0, "text": "原文"}])}).getvalue()
        calls = []

        def route(request):
            calls.append(request)
            if request.url.path.endswith("/file-urls/batch"):
                self.assertEqual(request.headers["Authorization"], "Bearer secret-token")
                return httpx.Response(200, json={"code": 0, "data": {
                    "batch_id": "batch-1", "file_urls": ["https://upload.example/file"]}})
            if request.url.host == "upload.example":
                self.assertEqual(request.read(), b"%PDF-1.7 test")
                self.assertNotIn("Authorization", request.headers)
                return httpx.Response(200)
            if request.url.path.endswith("/batch/batch-1"):
                return httpx.Response(200, json={"code": 0, "data": {"extract_result": [
                    {"state": "done", "full_zip_url": "https://result.example/archive"}]}})
            if request.url.host == "result.example":
                return httpx.Response(200, content=package)
            raise AssertionError(request.url)

        with tempfile.TemporaryDirectory() as directory:
            pdf = Path(directory) / "sample.pdf"
            pdf.write_bytes(b"%PDF-1.7 test")
            result = submit_pdf(pdf, "secret-token", "vlm", transport=httpx.MockTransport(route))
        self.assertEqual(result["blocks"][0]["text"], "原文")
        self.assertEqual(sum(r.url.host == "upload.example" for r in calls), 1)
        self.assertTrue(all("secret-token" not in str(request.headers) for request in calls))

    def test_incomplete_result_is_never_returned(self):
        def route(request):
            if request.url.path.endswith("/file-urls/batch"):
                return httpx.Response(200, json={"code": 0, "data": {
                    "batch_id": "batch-1", "file_urls": ["https://upload.example/file"]}})
            if request.url.host == "upload.example":
                return httpx.Response(200)
            return httpx.Response(200, json={"code": 0, "data": {"extract_result": [
                {"state": "failed", "err_msg": "private provider details"}]}})

        with tempfile.TemporaryDirectory() as directory:
            pdf = Path(directory) / "sample.pdf"
            pdf.write_bytes(b"%PDF-1.7 test")
            with self.assertRaisesRegex(MinerUError, "MINERU_PROCESSING_FAILED") as caught:
                submit_pdf(pdf, "secret-token", "vlm",
                           transport=httpx.MockTransport(route), poll_interval=0)
        self.assertNotIn("private provider details", str(caught.exception))

    def test_saved_batch_is_polled_without_creating_or_uploading_again(self):
        package = self.package({"doc_content_list.json": json.dumps([
            {"type": "text", "page_idx": 0, "text": "原文"}])}).getvalue()
        calls = []

        def route(request):
            calls.append(request.method)
            self.assertEqual(request.method, "GET")
            if request.url.host == "mineru.net":
                self.assertTrue(request.url.path.endswith("/batch/saved-batch"))
                return httpx.Response(200, json={"code": 0, "data": {"extract_result": [
                    {"state": "done", "full_zip_url": "https://result.example/archive"}]}})
            return httpx.Response(200, content=package)

        with tempfile.TemporaryDirectory() as directory:
            pdf = Path(directory) / "sample.pdf"
            pdf.write_bytes(b"%PDF-1.7 test")
            result = submit_pdf(pdf, "secret-token", "vlm", batch_id="saved-batch",
                                transport=httpx.MockTransport(route))
        self.assertEqual(result["batchId"], "saved-batch")
        self.assertEqual(calls, ["GET", "GET"])

    def test_checkpoint_failure_prevents_upload(self):
        calls = []

        def route(request):
            calls.append(request.method)
            return httpx.Response(200, json={"code": 0, "data": {
                "batch_id": "batch-1", "file_urls": ["https://upload.example/file"]}})

        def checkpoint(batch):
            self.assertEqual(batch, "batch-1")
            raise RuntimeError("checkpoint unavailable")

        with tempfile.TemporaryDirectory() as directory:
            pdf = Path(directory) / "sample.pdf"
            pdf.write_bytes(b"%PDF-1.7 test")
            with self.assertRaisesRegex(RuntimeError, "checkpoint unavailable"):
                submit_pdf(pdf, "secret-token", "vlm", on_batch_created=checkpoint,
                           transport=httpx.MockTransport(route))
        self.assertEqual(calls, ["POST"])

    def test_download_url_requires_https_and_does_not_follow_redirects(self):
        def route(request):
            if request.url.path.endswith("/file-urls/batch"):
                return httpx.Response(200, json={"code": 0, "data": {
                    "batch_id": "batch-1", "file_urls": ["https://upload.example/file"]}})
            if request.url.host == "upload.example":
                return httpx.Response(200)
            return httpx.Response(200, json={"code": 0, "data": {"extract_result": [
                {"state": "done", "full_zip_url": "http://127.0.0.1/private"}]}})

        with tempfile.TemporaryDirectory() as directory:
            pdf = Path(directory) / "sample.pdf"
            pdf.write_bytes(b"%PDF-1.7 test")
            with self.assertRaisesRegex(MinerUError, "MINERU_INVALID_DOWNLOAD_URL"):
                submit_pdf(pdf, "secret-token", "vlm",
                           transport=httpx.MockTransport(route), poll_interval=0)
