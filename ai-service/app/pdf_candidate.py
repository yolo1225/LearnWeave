"""PDF v2 候选：不把供应商任意 JSON 直接变成可发布业务结果。"""
from typing import Annotated, Literal
from uuid import UUID

from pydantic import BaseModel, ConfigDict, Field, model_validator


class StrictModel(BaseModel):
    model_config = ConfigDict(extra="forbid", strict=True)


class PdfLimits(StrictModel):
    maxInputBytes: int = Field(ge=1, le=200_000_000)
    maxPages: int = Field(ge=1, le=200)
    maxArchiveBytes: int = Field(ge=1, le=536_870_912)
    maxUncompressedBytes: int = Field(ge=1, le=1_073_741_824)
    maxArchiveEntries: int = Field(ge=1, le=20_000)
    maxJsonBytes: int = Field(ge=1, le=67_108_864)
    maxBlocks: int = Field(ge=1, le=20_000)
    maxTextCodePoints: int = Field(ge=1, le=1_000_000)
    maxImages: int = Field(ge=1, le=1000)
    maxImageBytes: int = Field(ge=1, le=20_000_000)
    maxImagePixels: int = Field(ge=1, le=40_000_000)
    maxDerivedBytes: int = Field(ge=1, le=1_000_000_000)
    maxTableRows: int = Field(ge=1, le=10_000)
    maxTableColumns: int = Field(ge=1, le=1000)
    maxTableCells: int = Field(ge=1, le=100_000)
    supplierTimeoutSeconds: int = Field(ge=30, le=7200)


class PageLocator(StrictModel):
    kind: Literal["pageRegion"] = "pageRegion"
    pageNumber: int = Field(ge=1)
    startCodePoint: int = Field(ge=0)
    endCodePoint: int = Field(ge=0)


class TextBlock(StrictModel):
    kind: Literal["text"] = "text"
    blockId: str = Field(pattern=r"^block-[0-9]+$")
    ordinal: int = Field(ge=0)
    text: str
    providerType: str = Field(default="text", pattern=r"^[a-z_]{1,64}$")
    locator: PageLocator


class ImagePayload(StrictModel):
    artifactId: str
    ocrBlockIds: list[str]
    captionBlockIds: list[str]


class ImageBlock(TextBlock):
    kind: Literal["image"] = "image"
    image: ImagePayload


class Cell(StrictModel):
    row: int = Field(ge=0)
    column: int = Field(ge=0)
    rowSpan: int = Field(ge=1)
    columnSpan: int = Field(ge=1)
    text: str
    headerRole: Literal["row", "column", "none", "unknown"]
    pageNumber: int = Field(ge=1)


class TablePayload(StrictModel):
    tableId: str
    partId: str
    captionBlockIds: list[str]
    structureStatus: Literal["available", "needs_review"] = "available"
    rowCount: int | None = Field(ge=1)
    columnCount: int | None = Field(ge=1)
    cells: list[Cell]
    previewArtifactId: str | None = None

    @model_validator(mode="after")
    def structure_is_explicit(self):
        if self.structureStatus == "available":
            if self.rowCount is None or self.columnCount is None or not self.cells:
                raise ValueError("INVALID_PDF_TABLE")
        elif self.rowCount is not None or self.columnCount is not None or self.cells:
            raise ValueError("INVALID_PDF_TABLE")
        return self


class TableBlock(TextBlock):
    kind: Literal["table"] = "table"
    table: TablePayload


Block = Annotated[TextBlock | ImageBlock | TableBlock, Field(discriminator="kind")]


class Page(StrictModel):
    pageNumber: int = Field(ge=1)
    reviewStatus: Literal["pending", "confirmed", "skipped"]


class Artifact(StrictModel):
    artifactId: str
    path: str = Field(min_length=1, max_length=512)
    pageNumber: int = Field(ge=1)
    mediaType: Literal["image/png", "image/jpeg"]
    byteSize: int = Field(ge=1)
    width: int = Field(ge=1)
    height: int = Field(ge=1)
    sha256: str = Field(pattern=r"^[0-9a-f]{64}$")


class PdfCandidate(StrictModel):
    schemaVersion: Literal["source-processing-2"]
    jobId: str
    sourceVersionId: str
    attempt: int = Field(ge=1)
    configVersion: int = Field(ge=1)
    configHash: str = Field(pattern=r"^[0-9a-f]{64}$")
    inputHash: str = Field(pattern=r"^[0-9a-f]{64}$")
    pageCount: int = Field(ge=1)
    pages: list[Page]
    blocks: list[Block]
    artifacts: list[Artifact]

    @model_validator(mode="after")
    def identities(self):
        UUID(self.jobId)
        UUID(self.sourceVersionId)
        return self

    def validate_limits(self, limits: PdfLimits):
        """显式传入冻结限额；不从当前配置反推历史候选的有效性。"""
        if (self.pageCount > limits.maxPages or len(self.blocks) > limits.maxBlocks
                or [p.pageNumber for p in self.pages] != list(range(1, self.pageCount + 1))):
            raise ValueError("INVALID_PDF_COVERAGE")
        if len(self.artifacts) > limits.maxImages:
            raise ValueError("PDF_RESOURCE_LIMIT")
        artifacts = {a.artifactId: a for a in self.artifacts}
        if len(artifacts) != len(self.artifacts):
            raise ValueError("INVALID_PDF_ARTIFACT")
        if sum(a.byteSize for a in self.artifacts) > limits.maxDerivedBytes:
            raise ValueError("PDF_RESOURCE_LIMIT")
        for artifact in self.artifacts:
            if (artifact.pageNumber > self.pageCount or artifact.byteSize > limits.maxImageBytes
                    or artifact.width * artifact.height > limits.maxImagePixels):
                raise ValueError("PDF_RESOURCE_LIMIT")
        offset = 0
        previous_page = 1
        block_ids = {b.blockId for b in self.blocks}
        block_pages = {b.blockId: b.locator.pageNumber for b in self.blocks}
        if len(block_ids) != len(self.blocks):
            raise ValueError("INVALID_PDF_BLOCK")
        for ordinal, block in enumerate(self.blocks):
            locator = block.locator
            if (block.ordinal != ordinal or block.blockId != f"block-{ordinal}"
                    or not previous_page <= locator.pageNumber <= self.pageCount
                    or locator.startCodePoint != offset
                    or locator.endCodePoint != offset + len(block.text)):
                raise ValueError("INVALID_PDF_BLOCK")
            offset += len(block.text)
            previous_page = locator.pageNumber
            if offset > limits.maxTextCodePoints:
                raise ValueError("PDF_RESOURCE_LIMIT")
            refs = []
            links = []
            if isinstance(block, ImageBlock):
                refs.append(block.image.artifactId)
                links = block.image.ocrBlockIds + block.image.captionBlockIds
            elif isinstance(block, TableBlock):
                table = block.table
                if ((table.rowCount is not None and table.rowCount > limits.maxTableRows)
                        or (table.columnCount is not None and table.columnCount > limits.maxTableColumns)
                        or len(table.cells) > limits.maxTableCells):
                    raise ValueError("PDF_RESOURCE_LIMIT")
                occupied = set()
                for cell in table.cells:
                    if (cell.pageNumber != locator.pageNumber
                            or table.rowCount is None or table.columnCount is None
                            or cell.row + cell.rowSpan > table.rowCount
                            or cell.column + cell.columnSpan > table.columnCount
                            or cell.rowSpan * cell.columnSpan > limits.maxTableCells):
                        raise ValueError("INVALID_PDF_TABLE")
                    for row in range(cell.row, cell.row + cell.rowSpan):
                        for column in range(cell.column, cell.column + cell.columnSpan):
                            if (row, column) in occupied:
                                raise ValueError("INVALID_PDF_TABLE")
                            occupied.add((row, column))
                            if len(occupied) > limits.maxTableCells:
                                raise ValueError("PDF_RESOURCE_LIMIT")
                links = table.captionBlockIds
                if table.previewArtifactId:
                    refs.append(table.previewArtifactId)
            if any(link not in block_ids or link == block.blockId
                   or block_pages[link] != locator.pageNumber for link in links):
                raise ValueError("INVALID_PDF_BLOCK_REFERENCE")
            if any(ref not in artifacts or artifacts[ref].pageNumber != locator.pageNumber for ref in refs):
                raise ValueError("INVALID_PDF_ARTIFACT_REFERENCE")
        return self
