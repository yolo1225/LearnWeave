import json
import tempfile
import unittest
import zipfile
from pathlib import Path

from tools.mineru_probe import inspect_zip


class MinerUProbeTests(unittest.TestCase):
    def test_inspect_zip_reports_structure_without_extracting(self):
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "result.zip"
            with zipfile.ZipFile(path, "w") as archive:
                archive.writestr("content_list.json", json.dumps([{"type": "text", "text": "示例"}]))
                archive.writestr("images/page-1.png", b"fake-image")
            report = inspect_zip(path)
            self.assertEqual(report["entries"], 2)
            self.assertEqual(report["json"][0]["name"], "content_list.json")
            self.assertEqual(report["images"], ["images/page-1.png"])
            self.assertFalse((Path(directory) / "images").exists())


if __name__ == "__main__":
    unittest.main()
