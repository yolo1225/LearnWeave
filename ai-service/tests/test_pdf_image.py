from io import BytesIO
import random
import unittest

from PIL import Image, PngImagePlugin
from app.pdf_image import ImageError, reencode, sanitize_image


class PdfImageTests(unittest.TestCase):
    def image(self, size=(12, 10)):
        stream = BytesIO()
        metadata = PngImagePlugin.PngInfo()
        metadata.add_text("private-note", "must not survive")
        Image.new("RGB", size, (20, 80, 40)).save(stream, format="PNG", pnginfo=metadata)
        return stream.getvalue()

    def test_subprocess_reencodes_pixels_and_strips_metadata(self):
        image = sanitize_image(self.image(), max_bytes=10_000, max_pixels=1000)
        self.assertEqual((image.width, image.height), (12, 10))
        with Image.open(BytesIO(image.data)) as decoded:
            self.assertNotIn("private-note", decoded.info)
            self.assertEqual(decoded.getpixel((0, 0)), (20, 80, 40))

    def test_rejects_forged_images_and_excessive_pixel_count(self):
        with self.assertRaisesRegex(ImageError, "INVALID_PDF_IMAGE"):
            reencode(b"<svg onload='bad()'/>", max_bytes=1000, max_pixels=1000)
        with self.assertRaisesRegex(ImageError, "PDF_IMAGE_RESOURCE_LIMIT"):
            reencode(self.image((20, 20)), max_bytes=10000, max_pixels=399)

    def test_encoded_byte_limit_is_checked_after_reencoding(self):
        source = BytesIO()
        Image.frombytes("RGB", (64, 64), random.Random(7).randbytes(64 * 64 * 3)).save(
            source, format="JPEG", quality=20)
        raw = source.getvalue()
        with self.assertRaisesRegex(ImageError, "PDF_IMAGE_TOO_LARGE"):
            reencode(raw, max_bytes=len(raw), max_pixels=4096)
