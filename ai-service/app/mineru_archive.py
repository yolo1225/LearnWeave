"""MinerU 候选包的有界读取；不解压文件，也不发布正式解析修订。"""
import json
import stat
from pathlib import PurePosixPath
from zipfile import BadZipFile, ZipFile


class ArchiveError(ValueError):
    """只携带稳定错误码，禁止附带供应商正文或下载 URL。"""


def read_candidate(path, *, max_entries, max_uncompressed_bytes, max_json_bytes,
                   max_artifact_bytes=20_000_000, max_artifacts=1000):
    """限额由调用方冻结配置提供；返回原始块和图像字节供后续结构核验。"""
    try:
        with ZipFile(path) as archive:
            entries = archive.infolist()
            if len(entries) > max_entries:
                raise ArchiveError("PDF_ARCHIVE_TOO_LARGE")
            names = set()
            total = 0
            for entry in entries:
                name = entry.filename
                parts = PurePosixPath(name).parts
                # 同时拒绝 Windows 路径、重复项和符号链接；不依赖解压器清理路径。
                if (not parts or name.startswith("/") or "\\" in name or ":" in name
                        or any(part in {"..", "."} for part in name.split("/"))
                        or name in names or stat.S_ISLNK(entry.external_attr >> 16)
                        or entry.flag_bits & 1):
                    raise ArchiveError("INVALID_PDF_ARCHIVE")
                names.add(name)
                total += entry.file_size
                if total > max_uncompressed_bytes:
                    raise ArchiveError("PDF_ARCHIVE_TOO_LARGE")
            lists = [e for e in entries if e.filename.endswith("_content_list.json")]
            if len(lists) != 1 or lists[0].file_size > max_json_bytes:
                raise ArchiveError("INVALID_PDF_CONTENT_LIST")
            with archive.open(lists[0]) as stream:
                raw = stream.read(max_json_bytes + 1)
            if len(raw) > max_json_bytes:
                raise ArchiveError("PDF_ARCHIVE_TOO_LARGE")
            blocks = json.loads(raw)
            if not isinstance(blocks, list) or not blocks:
                raise ArchiveError("INVALID_PDF_CONTENT_LIST")
            for block in blocks:
                if (not isinstance(block, dict) or type(block.get("page_idx")) is not int
                        or block["page_idx"] < 0 or not isinstance(block.get("type"), str)):
                    raise ArchiveError("INVALID_PDF_CONTENT_LIST")
                image = block.get("img_path")
                if image:
                    # 路径相对 content_list 所在目录；不接受外部 URL 和越级资源。
                    if not isinstance(image, str) or "\\" in image or ":" in image:
                        raise ArchiveError("INVALID_PDF_ARTIFACT")
                    reference = PurePosixPath(image)
                    if reference.is_absolute() or ".." in reference.parts:
                        raise ArchiveError("INVALID_PDF_ARTIFACT")
                    resolved = str(PurePosixPath(lists[0].filename).parent / reference)
                    if resolved not in names or archive.getinfo(resolved).is_dir():
                        raise ArchiveError("MISSING_PDF_ARTIFACT")
            references = {str(PurePosixPath(lists[0].filename).parent / PurePosixPath(block["img_path"]))
                          for block in blocks if block.get("img_path")}
            if len(references) > max_artifacts:
                raise ArchiveError("PDF_RESOURCE_LIMIT")
            artifacts = {}
            for name in references:
                info = archive.getinfo(name)
                if info.file_size > max_artifact_bytes:
                    raise ArchiveError("PDF_RESOURCE_LIMIT")
                with archive.open(info) as stream:
                    data = stream.read(max_artifact_bytes + 1)
                if len(data) != info.file_size or len(data) > max_artifact_bytes:
                    raise ArchiveError("INVALID_PDF_ARTIFACT")
                artifacts[name] = data
            # 这里只生成候选元数据；页覆盖、图片解码、表格净化仍由下一阶段验证。
            return {"blocks": blocks, "entries": len(entries), "uncompressedBytes": total,
                    "artifacts": artifacts, "contentListPath": lists[0].filename}
    except ArchiveError:
        raise
    except (BadZipFile, UnicodeError, json.JSONDecodeError, OSError, RuntimeError) as error:
        raise ArchiveError("INVALID_PDF_ARCHIVE") from error
