"""PDF 派生图片的独立进程解码与重新编码，输出不携带 EXIF/ICC/文本元数据。"""
from dataclasses import dataclass
from hashlib import sha256
from io import BytesIO
from pathlib import Path
import json
import subprocess
import sys
from tempfile import TemporaryDirectory

from PIL import Image, ImageOps, UnidentifiedImageError


class ImageError(ValueError):
    pass


class BoundedBuffer(BytesIO):
    def __init__(self, maximum):
        super().__init__()
        self.maximum = maximum

    def write(self, value):
        if self.tell() + len(value) > self.maximum:
            raise ImageError("PDF_IMAGE_TOO_LARGE")
        return super().write(value)


@dataclass(frozen=True)
class SanitizedImage:
    data: bytes
    width: int
    height: int
    sha256: str
    media_type: str = "image/png"


def reencode(raw: bytes, *, max_bytes: int, max_pixels: int):
    """仅供隔离子进程及单元测试调用；业务 worker 应调用 sanitize_image。"""
    if not raw or len(raw) > max_bytes:
        raise ImageError("PDF_IMAGE_TOO_LARGE")
    try:
        with Image.open(BytesIO(raw), formats=["PNG", "JPEG"]) as image:
            if image.width * image.height > max_pixels or getattr(image, "n_frames", 1) != 1:
                raise ImageError("PDF_IMAGE_RESOURCE_LIMIT")
            image.verify()
        with Image.open(BytesIO(raw), formats=["PNG", "JPEG"]) as image:
            image.load()
            oriented = ImageOps.exif_transpose(image)
            mode = "RGBA" if "A" in oriented.getbands() or "transparency" in oriented.info else "RGB"
            converted = oriented.convert(mode)
            # 新图像对象隔离全部源元数据；只复制展示所需像素。
            clean = Image.frombytes(mode, converted.size, converted.tobytes())
            output = BoundedBuffer(max_bytes)
            clean.save(output, format="PNG")
            data = output.getvalue()
            return SanitizedImage(data, clean.width, clean.height, sha256(data).hexdigest())
    except ImageError:
        raise
    except (UnidentifiedImageError, OSError, ValueError, Image.DecompressionBombError) as error:
        raise ImageError("INVALID_PDF_IMAGE") from error


def sanitize_image(raw: bytes, *, max_bytes: int, max_pixels: int, timeout_seconds: int = 15):
    if (type(max_bytes) is not int or not 1 <= max_bytes <= 20_000_000
            or type(max_pixels) is not int or not 1 <= max_pixels <= 40_000_000
            or not 1 <= timeout_seconds <= 60 or len(raw) > max_bytes):
        raise ImageError("PDF_IMAGE_RESOURCE_LIMIT")
    with TemporaryDirectory(prefix="learnweave-image-") as directory:
        root = Path(directory)
        (root / "input").write_bytes(raw)
        try:
            result = subprocess.run([sys.executable, "-m", "app.pdf_image", directory,
                str(max_bytes), str(max_pixels)], capture_output=True, timeout=timeout_seconds, check=False)
        except subprocess.TimeoutExpired as error:
            raise ImageError("PDF_IMAGE_TIMEOUT") from error
        if result.returncode != 0:
            code = result.stdout.decode("ascii", errors="ignore").strip()
            if code not in {"PDF_IMAGE_TOO_LARGE", "PDF_IMAGE_RESOURCE_LIMIT", "INVALID_PDF_IMAGE"}:
                code = "INVALID_PDF_IMAGE"
            raise ImageError(code)
        try:
            metadata = json.loads(result.stdout)
            output = root / "output"
            if output.stat().st_size > max_bytes:
                raise ImageError("PDF_IMAGE_TOO_LARGE")
            data = output.read_bytes()
            if (sha256(data).hexdigest() != metadata["sha256"]
                    or metadata["width"] * metadata["height"] > max_pixels):
                raise ImageError("INVALID_PDF_IMAGE")
            return SanitizedImage(data, metadata["width"], metadata["height"], metadata["sha256"])
        except (OSError, KeyError, TypeError, ValueError) as error:
            raise ImageError("INVALID_PDF_IMAGE") from error


if __name__ == "__main__":
    root = Path(sys.argv[1])
    try:
        image = reencode((root / "input").read_bytes(), max_bytes=int(sys.argv[2]), max_pixels=int(sys.argv[3]))
        (root / "output").write_bytes(image.data)
        print(json.dumps({"width": image.width, "height": image.height, "sha256": image.sha256}))
    except ImageError as error:
        print(str(error))
        sys.exit(1)
