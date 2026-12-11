"""供应商 content_list 到 v2 候选的确定性投影，不调用模型补写原文。"""
from app.pdf_candidate import (Artifact, ImageBlock, ImagePayload, Page, PageLocator,
                               PdfCandidate, PdfLimits, TableBlock, TablePayload, TextBlock)
from app.pdf_table import parse_table, TableError


def normalize_candidate(raw_blocks: list, *, job_id: str, source_version_id: str,
                        attempt: int, config_version: int, config_hash: str,
                        input_hash: str, page_count: int, limits: PdfLimits,
                        artifact_refs: dict[str, Artifact]):
    if not 1 <= page_count <= limits.maxPages or len(raw_blocks) > limits.maxBlocks:
        raise ValueError("PDF_RESOURCE_LIMIT")
    blocks = []
    offset = 0
    previous_page = 1

    def append(kind, text, page, provider_type=None, **payload):
        nonlocal offset
        if not isinstance(text, str) or any(0xD800 <= ord(c) <= 0xDFFF for c in text):
            raise ValueError("INVALID_PDF_TEXT")
        ordinal = len(blocks)
        if ordinal >= limits.maxBlocks or offset + len(text) > limits.maxTextCodePoints:
            raise ValueError("PDF_RESOURCE_LIMIT")
        values = dict(blockId=f"block-{ordinal}", ordinal=ordinal, text=text,
                      providerType=provider_type or kind,
                      locator=PageLocator(pageNumber=page, startCodePoint=offset,
                                          endCodePoint=offset + len(text)))
        cls = {"text": TextBlock, "image": ImageBlock, "table": TableBlock}[kind]
        block = cls(**values, **payload)
        blocks.append(block)
        offset += len(text)
        return block

    def caption_values(raw, key):
        values = raw.get(key, [])
        if not isinstance(values, list) or any(not isinstance(value, str) for value in values):
            raise ValueError("INVALID_PDF_CAPTION")
        return values

    for raw in raw_blocks:
        if not isinstance(raw, dict) or type(raw.get("page_idx")) is not int:
            raise ValueError("INVALID_PDF_CONTENT_LIST")
        page = raw["page_idx"] + 1
        if not previous_page <= page <= page_count:
            raise ValueError("INVALID_PDF_COVERAGE")
        previous_page = page
        kind = raw.get("type")
        if kind in {"text", "equation", "interline_equation", "code", "header", "footer", "page_number"}:
            # 供应商未提供 OCR 来源/置信度时不猜测，不改变 SQL 或公式字符。
            append("text", raw.get("text", ""), page, provider_type=kind)
        elif kind == "list":
            items = raw.get("list_items")
            if not isinstance(items, list) or any(not isinstance(item, str) for item in items):
                raise ValueError("UNSUPPORTED_PDF_CONTENT")
            append("text", "\n".join(items), page)
        elif kind == "image":
            reference = artifact_refs.get(raw.get("img_path"))
            if reference is None or reference.pageNumber != page:
                raise ValueError("MISSING_PDF_ARTIFACT")
            image = append("image", "", page, image=ImagePayload(
                artifactId=reference.artifactId, ocrBlockIds=[], captionBlockIds=[]))
            for caption in caption_values(raw, "image_caption"):
                image.image.captionBlockIds.append(append("text", caption, page).blockId)
            for footnote in caption_values(raw, "image_footnote"):
                append("text", footnote, page)
        elif kind == "table":
            reference = None
            if raw.get("img_path"):
                reference = artifact_refs.get(raw["img_path"])
                if reference is None or reference.pageNumber != page:
                    raise ValueError("MISSING_PDF_ARTIFACT")
            table_id = f"table-{len(blocks)}"
            try:
                table = parse_table(raw.get("table_body"), page_number=page,
                                    table_id=table_id, limits=limits)
            except TableError as error:
                if str(error) == "PDF_RESOURCE_LIMIT":
                    raise
                table = TablePayload(tableId=table_id, partId=f"{table_id}-page-{page}",
                    captionBlockIds=[], structureStatus="needs_review", rowCount=None,
                    columnCount=None, cells=[], previewArtifactId=reference.artifactId if reference else None)
            if reference is not None:
                table.previewArtifactId = reference.artifactId
            # 投影只包含真实单元格；缺失格不补零、不复制合并格内容。
            row_cells = [[] for _ in range(table.rowCount or 0)]
            for cell in table.cells:
                row_cells[cell.row].append(cell.text)
            rows = ["\t".join(cells) for cells in row_cells]
            block = append("table", "\n".join(rows), page, table=table)
            for caption in caption_values(raw, "table_caption"):
                block.table.captionBlockIds.append(append("text", caption, page).blockId)
            for footnote in caption_values(raw, "table_footnote"):
                append("text", footnote, page)
        else:
            # 不认识的供应商块不能静默丢弃成“完整解析成功”。
            raise ValueError("UNSUPPORTED_PDF_CONTENT")
    candidate = PdfCandidate(schemaVersion="source-processing-2", jobId=job_id,
        sourceVersionId=source_version_id, attempt=attempt, configVersion=config_version,
        configHash=config_hash, inputHash=input_hash, pageCount=page_count,
        pages=[Page(pageNumber=number, reviewStatus="pending") for number in range(1, page_count + 1)],
        blocks=blocks, artifacts=list(artifact_refs.values()))
    return candidate.validate_limits(limits)
