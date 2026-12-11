"""离线复核已取回的 MinerU 样本，不提交任务、不读取 Token、不输出正文。"""
import argparse
import json
from pathlib import Path, PurePosixPath
import sys
import uuid
from zipfile import ZipFile

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from app.mineru_archive import read_candidate
from app.pdf_candidate import Artifact, PdfLimits
from app.pdf_image import sanitize_image
from app.pdf_normalization import normalize_candidate


def check(path, page_count, limits):
    raw = read_candidate(path, max_entries=limits.maxArchiveEntries,
        max_uncompressed_bytes=limits.maxUncompressedBytes, max_json_bytes=limits.maxJsonBytes)
    refs = {}
    image_cache = {}
    with ZipFile(path) as archive:
        content = next(entry for entry in archive.infolist() if entry.filename.endswith("_content_list.json"))
        for block in raw["blocks"]:
            relative = block.get("img_path")
            if not relative or relative in refs:
                continue
            entry = archive.getinfo(str(PurePosixPath(content.filename).parent / relative))
            if entry.file_size > limits.maxImageBytes:
                raise ValueError("PDF_IMAGE_TOO_LARGE")
            data = archive.read(entry)
            # 相同图像的解码只在本次完整归档验证内复用，不是跨 attempt OCR 缓存。
            import hashlib
            digest = hashlib.sha256(data).hexdigest()
            if digest not in image_cache:
                image_cache[digest] = sanitize_image(data, max_bytes=limits.maxImageBytes,
                                                      max_pixels=limits.maxImagePixels)
            image = image_cache[digest]
            refs[relative] = Artifact(artifactId=str(uuid.uuid4()), pageNumber=block["page_idx"] + 1,
                mediaType="image/png", byteSize=len(image.data), width=image.width,
                height=image.height, sha256=image.sha256)
    candidate = normalize_candidate(raw["blocks"], job_id=str(uuid.uuid4()),
        source_version_id=str(uuid.uuid4()), attempt=1, config_version=1,
        config_hash="a" * 64, input_hash="b" * 64, page_count=page_count,
        limits=limits, artifact_refs=refs)
    return {"pageCount": candidate.pageCount, "blocks": len(candidate.blocks),
            "images": len(candidate.artifacts), "tables": sum(b.kind == "table" for b in candidate.blocks),
            "allPagesPendingHumanReview": all(page.reviewStatus == "pending" for page in candidate.pages)}


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("archive", type=Path)
    parser.add_argument("--pages", type=int, required=True)
    args = parser.parse_args()
    limits = PdfLimits(maxInputBytes=50_000_000, maxPages=200, maxArchiveBytes=134_217_728,
        maxUncompressedBytes=536_870_912, maxArchiveEntries=10_000, maxJsonBytes=16_777_216,
        maxBlocks=10_000, maxTextCodePoints=1_000_000, maxImages=500, maxImageBytes=10_000_000,
        maxImagePixels=20_000_000, maxDerivedBytes=500_000_000, maxTableRows=2000,
        maxTableColumns=200, maxTableCells=20_000, supplierTimeoutSeconds=1800)
    try:
        print(json.dumps(check(args.archive, args.pages, limits), ensure_ascii=False))
    except Exception as error:
        # 不输出供应商字段内容或用户原件路径。
        print(json.dumps({"outcome": "failed", "errorType": type(error).__name__}))
        sys.exit(1)
