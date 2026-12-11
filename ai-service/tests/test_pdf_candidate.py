import unittest
import uuid

from pydantic import ValidationError
from app.pdf_candidate import Artifact, PdfCandidate, PdfLimits
from app.pdf_table import parse_table, TableError
from app.pdf_normalization import normalize_candidate


class PdfCandidateTests(unittest.TestCase):
    def setUp(self):
        self.limits = PdfLimits(
            maxInputBytes=1000, maxPages=3, maxArchiveBytes=2000,
            maxUncompressedBytes=3000, maxArchiveEntries=10, maxJsonBytes=2000,
            maxBlocks=10, maxTextCodePoints=100, maxImages=2, maxImageBytes=100,
            maxImagePixels=10000, maxDerivedBytes=200, maxTableRows=10,
            maxTableColumns=10, maxTableCells=20, supplierTimeoutSeconds=60)
        self.data = dict(schemaVersion="source-processing-2", jobId=str(uuid.uuid4()),
                         sourceVersionId=str(uuid.uuid4()), attempt=1, configVersion=7,
                         configHash="a" * 64, inputHash="b" * 64, pageCount=1,
                         pages=[dict(pageNumber=1, reviewStatus="pending")], artifacts=[],
                         blocks=[dict(kind="text", blockId="block-0", ordinal=0, text="中😀文",
                                      locator=dict(kind="pageRegion", pageNumber=1,
                                                   startCodePoint=0, endCodePoint=3))])

    def validate(self):
        return PdfCandidate.model_validate(self.data).validate_limits(self.limits)

    def test_emoji_uses_code_points_and_page_coverage_is_complete(self):
        self.validate()
        self.data["blocks"][0]["locator"]["endCodePoint"] = 4
        with self.assertRaisesRegex(ValueError, "INVALID_PDF_BLOCK"):
            self.validate()

    def test_unknown_fields_and_mixed_block_payloads_are_rejected(self):
        self.data["blocks"][0]["image"] = {"artifactId": "x"}
        with self.assertRaises(ValidationError):
            self.validate()

    def test_image_reference_must_match_same_physical_page(self):
        self.data["blocks"] = [dict(kind="image", blockId="block-0", ordinal=0, text="",
            locator=dict(kind="pageRegion", pageNumber=1, startCodePoint=0, endCodePoint=0),
            image=dict(artifactId="image-1", ocrBlockIds=[], captionBlockIds=[]))]
        with self.assertRaisesRegex(ValueError, "INVALID_PDF_ARTIFACT_REFERENCE"):
            self.validate()
        self.data["artifacts"] = [dict(artifactId="image-1", pageNumber=1, mediaType="image/png",
            path="images/a.png", byteSize=90, width=10, height=10, sha256="c" * 64)]
        self.validate()

    def test_missing_page_is_never_silently_published(self):
        self.data["pageCount"] = 2
        with self.assertRaisesRegex(ValueError, "INVALID_PDF_COVERAGE"):
            self.validate()

    def test_merged_table_cells_cannot_overlap_or_cross_page(self):
        cell = dict(row=0, column=0, rowSpan=1, columnSpan=2, text="表头",
                    headerRole="unknown", pageNumber=1)
        self.data["blocks"][0].update(kind="table", table=dict(tableId="t", partId="p",
            captionBlockIds=[], rowCount=1, columnCount=2, cells=[cell]))
        self.validate()
        self.data["blocks"][0]["table"]["cells"].append(dict(cell, column=1, columnSpan=1))
        with self.assertRaisesRegex(ValueError, "INVALID_PDF_TABLE"):
            self.validate()

    def test_html_table_retains_spans_and_symbols_without_rendering_html(self):
        table = parse_table('<table><tr><th rowspan="2">SQL</th><td>&lt;= -1</td></tr>'
                            '<tr><td>NULL<br>未知</td></tr></table>',
                            page_number=1, table_id="t1", limits=self.limits)
        self.assertEqual(table.rowCount, 2)
        self.assertEqual(table.columnCount, 2)
        self.assertEqual(table.cells[0].rowSpan, 2)
        self.assertEqual(table.cells[1].text, "<= -1")
        self.assertEqual(table.cells[2].column, 1)
        self.assertEqual(table.cells[2].text, "NULL\n未知")

    def test_html_table_rejects_scripts_nested_tables_and_resource_exhaustion(self):
        for html in ('<table><script>bad()</script></table>',
                     '<table><tr><td><table></table></td></tr></table>',
                     '<table><tr><td colspan="10000000">x</td></tr></table>'):
            with self.assertRaises(TableError):
                parse_table(html, page_number=1, table_id="t1", limits=self.limits)

    def test_normalization_keeps_empty_pages_pending_and_table_symbols_exact(self):
        values = dict(job_id=self.data["jobId"], source_version_id=self.data["sourceVersionId"],
                      attempt=1, config_version=7, config_hash="a" * 64, input_hash="b" * 64,
                      page_count=2, limits=self.limits, artifact_refs={})
        raw = [dict(type="text", page_idx=0, text="中😀文"),
               dict(type="table", page_idx=0, table_body="<table><tr><td>&lt;= -1</td></tr></table>",
                    table_caption=["表一"])]
        candidate = normalize_candidate(raw, **values)
        self.assertEqual([page.reviewStatus for page in candidate.pages], ["pending", "pending"])
        self.assertEqual(candidate.blocks[1].text, "<= -1")
        self.assertEqual(candidate.blocks[1].locator.startCodePoint, 3)
        self.assertEqual(candidate.blocks[1].table.captionBlockIds, ["block-2"])
        with self.assertRaisesRegex(ValueError, "UNSUPPORTED_PDF_CONTENT"):
            normalize_candidate([dict(type="unknown", page_idx=0)], **values)

    def test_missing_table_structure_retains_preview_without_invented_cells(self):
        candidate = normalize_candidate([dict(type="table", page_idx=0, img_path="table.png")],
            job_id=self.data["jobId"], source_version_id=self.data["sourceVersionId"],
            attempt=1, config_version=7, config_hash="a" * 64, input_hash="b" * 64,
            page_count=1, limits=self.limits, artifact_refs={"table.png": Artifact(
                artifactId="preview", path="table.png", pageNumber=1, mediaType="image/png", byteSize=10,
                width=10, height=10, sha256="c" * 64)})
        table = candidate.blocks[0].table
        self.assertEqual(table.structureStatus, "needs_review")
        self.assertIsNone(table.rowCount)
        self.assertEqual(table.cells, [])
        self.assertEqual(candidate.blocks[0].text, "")

    def test_missing_table_preview_can_only_remain_an_explicit_review_candidate(self):
        candidate = normalize_candidate([dict(type="table", page_idx=0)],
            job_id=self.data["jobId"], source_version_id=self.data["sourceVersionId"],
            attempt=1, config_version=7, config_hash="a" * 64, input_hash="b" * 64,
            page_count=1, limits=self.limits, artifact_refs={})
        self.assertIsNone(candidate.blocks[0].table.previewArtifactId)
        self.assertEqual(candidate.blocks[0].table.structureStatus, "needs_review")
        self.assertEqual(candidate.pages[0].reviewStatus, "pending")
