"""结构切分：存储块不是语义边界，所有范围使用Python Unicode码点。"""
from dataclasses import dataclass
import re
from langchain_core.documents import Document
from langchain_text_splitters import RecursiveCharacterTextSplitter
from markdown_it import MarkdownIt
from app.config import digest


# UTF-8字节数是保守输入预算，避免用不匹配的模型tokenizer低估费用/限额。
def token_bound(text: str) -> int:
    return len(text.encode("utf-8"))


@dataclass
class Unit:
    start: int
    end: int
    kind: str
    section: tuple[str, ...]
    truncated: bool = False


def structures(text: str, markdown: bool) -> list[Unit]:
    lines = text.splitlines(keepends=True)
    offsets = [0]
    for line in lines:
        offsets.append(offsets[-1] + len(line))
    if markdown:
        tokens = MarkdownIt("commonmark").enable("table").parse(text)
        result, section = [], []
        for i, token in enumerate(tokens):
            if token.map is None or token.level != 0 or token.nesting == -1:
                continue
            start, end = (offsets[n] for n in token.map)
            if token.type == "heading_open":
                level = int(token.tag[1:])
                title = tokens[i + 1].content
                section = section[:level - 1] + [title]
            result.append(Unit(start, end, token.type.removesuffix("_open"), tuple(section)))
        return result
    result, section = [], ()
    for match in re.finditer(r"\S[^\n]*(?:\n(?![ \t]*\n)[^\n]*)*", text):
        body = match.group()
        if re.fullmatch(r"(?:第[一二三四五六七八九十0-9]+[章节]|[0-9]+[.、]).{1,80}", body):
            section = (body.strip(),)
        result.append(Unit(match.start(), match.end(), "paragraph", section))
    return result


def bounded_units(text: str, unit: Unit, limit: int) -> list[Unit]:
    if token_bound(text[unit.start:unit.end]) <= limit:
        return [unit]
    # 代码只在完整行上优先拆分；无法确认语句完整时一律标记截断。
    code = unit.kind in {"fence", "code_block", "table"}
    if unit.kind == "paragraph":
        splitter = RecursiveCharacterTextSplitter(
            separators=[r"(?<=[。！？!?])|(?<=\n)"],
            is_separator_regex=True,
            keep_separator="end",
            length_function=token_bound,
            chunk_size=limit,
            chunk_overlap=0,
            strip_whitespace=False,
            add_start_index=True,
        )
        original = text[unit.start:unit.end]
        pieces = splitter.split_documents([Document(page_content=original)])
        cursor = 0
        split_units = []
        for piece in pieces:
            body = piece.page_content
            end = cursor + len(body)
            if (piece.metadata["start_index"] != cursor or original[cursor:end] != body
                    or token_bound(body) > limit):
                break
            split_units.append(Unit(unit.start + cursor, unit.start + end, unit.kind, unit.section))
            cursor = end
        if cursor == len(original):
            return split_units
    pattern = r"(?<=\n)" if code else r"(?<=[。！？!?])|(?<=\n)"
    pieces = re.split(pattern, text[unit.start:unit.end])
    result, begin, cursor = [], unit.start, unit.start
    for piece in pieces:
        stop = cursor + len(piece)
        if token_bound(text[begin:stop]) > limit and cursor > begin:
            result.append(Unit(begin, cursor, unit.kind, unit.section, code))
            begin = cursor
        # 超长原子单元最终以码点兜底，不截断UTF-8字符。
        while token_bound(text[begin:stop]) > limit:
            end = begin
            used = 0
            while end < stop and used + token_bound(text[end]) <= limit:
                used += token_bound(text[end]); end += 1
            if end == begin:
                raise ValueError("TOKEN_LIMIT_TOO_SMALL")
            result.append(Unit(begin, end, unit.kind, unit.section, True))
            begin = end
        cursor = stop
    if begin < unit.end:
        result.append(Unit(begin, unit.end, unit.kind, unit.section, code))
    return result


def build_chunks(blocks: list[dict], revision: str, fmt: str, config: dict, profile: str):
    end, ids = 0, set()
    for block in blocks:
        if (block["startCodePoint"] != end or block["endCodePoint"] - end != len(block["text"])
                or block["blockId"] in ids):
            raise ValueError("INVALID_BLOCK_RANGE")
        ids.add(block["blockId"]); end = block["endCodePoint"]
    text = "".join(b["text"] for b in blocks)
    units = structures(text, fmt in {"md", "markdown"})
    if not units:
        raise ValueError("EMPTY_TEXT")
    children = [child for unit in units for child in bounded_units(text, unit, config["childTokenLimit"])]
    if len(children) > config["maxChildren"]:
        raise ValueError("TOO_MANY_CHUNKS")
    # 同节相邻结构单元组成有界父级，代码与紧邻解释可落同一父级。
    groups = []
    for unit in children:
        if (groups and groups[-1][-1].section == unit.section
                and token_bound(text[groups[-1][0].start:unit.end]) <= config["parentTokenLimit"]):
            groups[-1].append(unit)
        else:
            groups.append([unit])
    chunks = []
    for group in groups:
        parent_id = digest([revision, "parent", group[0].start, group[-1].end, profile])
        for kind, unit in [("parent", Unit(group[0].start, group[-1].end, "section", group[0].section))] + [("child", c) for c in group]:
            spans = [{"blockId": b["blockId"], "localStart": max(unit.start, b["startCodePoint"]) - b["startCodePoint"],
                      "localEnd": min(unit.end, b["endCodePoint"]) - b["startCodePoint"],
                      **({"pageNumber": b["pageNumber"]} if b.get("pageNumber") else {})}
                     for b in blocks if b["startCodePoint"] < unit.end and b["endCodePoint"] > unit.start]
            body = text[unit.start:unit.end]
            chunks.append({"chunkId": digest([revision, kind, unit.start, unit.end, profile]),
                           "parentId": parent_id if kind == "child" else None,
                           "kind": kind, "unitKind": unit.kind, "sectionPath": list(unit.section),
                           "startCodePoint": unit.start, "endCodePoint": unit.end,
                           "blockSpans": spans, "boundaryTruncated": unit.truncated,
                           "textSha256": __import__("hashlib").sha256(body.encode()).hexdigest()})
    return text, chunks
