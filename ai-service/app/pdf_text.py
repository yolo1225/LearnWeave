"""Extract ordered text pages in a child process without rendering."""

import argparse
import io
import json
import subprocess
import sys

from pypdf import PdfReader
from pypdf.errors import PyPdfError


MAX_BYTES = 50 * 1024 * 1024
MAX_PAGES = 200
MAX_CODE_POINTS = 1_000_000


def failure(code, page=None):
    return {"failureCode": code, "pageNumber": page}


def extract_in_subprocess(original: bytes):
    if len(original) > MAX_BYTES:
        return failure("PDF_SIZE_LIMIT")
    try:
        result = subprocess.run(
            [sys.executable, "-m", "app.pdf_text"], input=original,
            capture_output=True, timeout=60, check=True,
        )
        return json.loads(result.stdout)
    except subprocess.TimeoutExpired:
        return failure("PDF_TIMEOUT")
    except (OSError, subprocess.CalledProcessError, ValueError):
        return failure("PDF_EXECUTOR_UNAVAILABLE")


def extract(original: bytes):
    if len(original) > MAX_BYTES:
        return failure("PDF_SIZE_LIMIT")
    if not original.startswith(b"%PDF-"):
        return failure("PDF_INVALID")
    page_number = None
    try:
        reader = PdfReader(io.BytesIO(original), strict=True)
        if reader.is_encrypted:
            return failure("PDF_ENCRYPTED")
        page_count = len(reader.pages)
        if page_count == 0:
            return failure("PDF_INVALID")
        if page_count > MAX_PAGES:
            return failure("PDF_PAGE_LIMIT")
        pages = []
        code_points = 0
        for page_number, page in enumerate(reader.pages, 1):
            value = page.extract_text().replace("\r\n", "\n").replace("\r", "\n").strip()
            if not value or "\x00" in value or "\ufffd" in value:
                return failure("PDF_PAGE_NEEDS_REVIEW", page_number)
            code_points += len(value) + (2 if pages else 0)
            if code_points > MAX_CODE_POINTS:
                return failure("PDF_TEXT_LIMIT", page_number)
            pages.append({"pageNumber": page_number, "text": value})
        return {"pages": pages}
    except (PyPdfError, ValueError, RecursionError):
        return failure("PDF_INVALID", page_number)


if __name__ == "__main__":
    argparse.ArgumentParser(description=__doc__).parse_args()
    print(json.dumps(extract(sys.stdin.buffer.read(MAX_BYTES + 1)), ensure_ascii=True))
