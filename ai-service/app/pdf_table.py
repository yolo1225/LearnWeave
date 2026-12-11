"""把供应商表格 HTML 转成受控单元格；原始 HTML 永不进入浏览器渲染。"""
from html.parser import HTMLParser

from app.pdf_candidate import Cell, PdfLimits, TablePayload


class TableError(ValueError):
    pass


class TableParser(HTMLParser):
    def __init__(self, limits: PdfLimits, page_number: int):
        super().__init__(convert_charrefs=True)
        self.limits = limits
        self.page = page_number
        self.depth = 0
        self.seen_table = False
        self.row = -1
        self.in_row = False
        self.current = None
        self.cells = []
        self.occupied = set()
        self.columns = 0

    def handle_starttag(self, tag, attrs):
        if tag not in {"table", "thead", "tbody", "tfoot", "tr", "td", "th", "br", "p", "span", "b", "strong", "i", "em", "sup", "sub"}:
            raise TableError("UNSUPPORTED_PDF_TABLE_MARKUP")
        if tag == "table":
            if self.depth or self.seen_table:
                raise TableError("NESTED_PDF_TABLE")
            self.depth = 1
            self.seen_table = True
        elif not self.depth:
            raise TableError("INVALID_PDF_TABLE")
        elif tag == "tr":
            if self.in_row or self.current is not None:
                raise TableError("INVALID_PDF_TABLE")
            self.row += 1
            self.in_row = True
            if self.row >= self.limits.maxTableRows:
                raise TableError("PDF_RESOURCE_LIMIT")
        elif tag in {"td", "th"}:
            if not self.in_row or self.current is not None:
                raise TableError("INVALID_PDF_TABLE")
            values = dict(attrs)
            try:
                row_span = int(values.get("rowspan", "1"))
                col_span = int(values.get("colspan", "1"))
            except (TypeError, ValueError) as error:
                raise TableError("INVALID_PDF_TABLE") from error
            column = 0
            while (self.row, column) in self.occupied:
                column += 1
            if (not 1 <= row_span <= self.limits.maxTableRows - self.row
                    or not 1 <= col_span <= self.limits.maxTableColumns - column
                    or row_span * col_span > self.limits.maxTableCells):
                raise TableError("PDF_RESOURCE_LIMIT")
            for row in range(self.row, self.row + row_span):
                for col in range(column, column + col_span):
                    if (row, col) in self.occupied:
                        raise TableError("INVALID_PDF_TABLE")
                    self.occupied.add((row, col))
                    if len(self.occupied) > self.limits.maxTableCells:
                        raise TableError("PDF_RESOURCE_LIMIT")
            self.columns = max(self.columns, column + col_span)
            # th 不能证明是行表头还是列表头；保留 unknown 等待人工判断。
            self.current = dict(row=self.row, column=column, rowSpan=row_span, columnSpan=col_span,
                                text="", headerRole="unknown", pageNumber=self.page)
        elif tag == "br" and self.current is not None:
            self.handle_data("\n")

    def handle_endtag(self, tag):
        if tag in {"td", "th"}:
            if self.current is None:
                raise TableError("INVALID_PDF_TABLE")
            self.cells.append(Cell(**self.current))
            self.current = None
        elif tag == "tr":
            if not self.in_row or self.current is not None:
                raise TableError("INVALID_PDF_TABLE")
            self.in_row = False
        elif tag == "table":
            if self.current is not None or self.in_row:
                raise TableError("INVALID_PDF_TABLE")
            self.depth = 0

    def handle_data(self, data):
        if self.current is not None:
            self.current["text"] += data
            if len(self.current["text"]) > self.limits.maxTextCodePoints:
                raise TableError("PDF_RESOURCE_LIMIT")
        elif data.strip():
            raise TableError("INVALID_PDF_TABLE")


def parse_table(html: str, *, page_number: int, table_id: str, limits: PdfLimits):
    if not isinstance(html, str):
        raise TableError("INVALID_PDF_TABLE")
    if len(html.encode("utf-8")) > limits.maxJsonBytes:
        raise TableError("PDF_RESOURCE_LIMIT")
    parser = TableParser(limits, page_number)
    parser.feed(html)
    parser.close()
    if parser.depth or parser.current is not None or parser.in_row or not parser.cells:
        raise TableError("INVALID_PDF_TABLE")
    row_count = max(cell.row + cell.rowSpan for cell in parser.cells)
    return TablePayload(tableId=table_id, partId=f"{table_id}-page-{page_number}",
                        captionBlockIds=[], rowCount=row_count, columnCount=parser.columns,
                        cells=parser.cells)
