from __future__ import annotations

import math
from pathlib import Path
from PIL import Image, ImageDraw, ImageFont

OUT = Path(r"C:\Users\loyo\Desktop\01_工作项目\2026.6挑战杯\Cognivia\deliverables\competition-final\01_作品设计实现方案\visio-figures-redrawn\01_总体架构_重绘.png")
OUT.parent.mkdir(parents=True, exist_ok=True)

W, H = 1600, 900
img = Image.new("RGB", (W, H), "white")
draw = ImageDraw.Draw(img)

FONT_REG = r"C:\Windows\Fonts\msyh.ttc"
FONT_BOLD = r"C:\Windows\Fonts\msyhbd.ttc"
FONT_SIMHEI = r"C:\Windows\Fonts\simhei.ttf"


def font(path: str, size: int):
    return ImageFont.truetype(path, size=size)


def text_box(text: str, fnt) -> tuple[int, int]:
    bb = draw.multiline_textbbox((0, 0), text, font=fnt, spacing=4, align="center")
    return bb[2] - bb[0], bb[3] - bb[1]


def fit_font(text: str, path: str, max_size: int, min_size: int, max_width: int):
    for size in range(max_size, min_size - 1, -1):
        fnt = font(path, size)
        bb = draw.textbbox((0, 0), text, font=fnt)
        if bb[2] - bb[0] <= max_width:
            return fnt
    return font(path, min_size)


def draw_centered_text(box, text, fnt, fill=(0, 0, 0), spacing=4):
    x1, y1, x2, y2 = box
    bb = draw.multiline_textbbox((0, 0), text, font=fnt, spacing=spacing, align="center")
    tw = bb[2] - bb[0]
    th = bb[3] - bb[1]
    x = x1 + (x2 - x1 - tw) / 2
    y = y1 + (y2 - y1 - th) / 2 - 1
    draw.multiline_text((x, y), text, font=fnt, fill=fill, spacing=spacing, align="center")


def draw_rect(box, fill=None, outline=(52, 52, 52), width=3, dashed=False):
    x1, y1, x2, y2 = box
    if fill is not None:
        draw.rectangle(box, fill=fill)
    if dashed:
        dash_len = 12
        gap = 8
        # top
        x = x1
        while x < x2:
            xe = min(x + dash_len, x2)
            draw.line((x, y1, xe, y1), fill=outline, width=width)
            x += dash_len + gap
        # bottom
        x = x1
        while x < x2:
            xe = min(x + dash_len, x2)
            draw.line((x, y2, xe, y2), fill=outline, width=width)
            x += dash_len + gap
        # left
        y = y1
        while y < y2:
            ye = min(y + dash_len, y2)
            draw.line((x1, y, x1, ye), fill=outline, width=width)
            y += dash_len + gap
        # right
        y = y1
        while y < y2:
            ye = min(y + dash_len, y2)
            draw.line((x2, y, x2, ye), fill=outline, width=width)
            y += dash_len + gap
    else:
        draw.rectangle(box, outline=outline, width=width)


def draw_arrow(start, end, fill=(60, 60, 60), width=4, head_len=16, head_w=10, dash=False):
    x1, y1 = start
    x2, y2 = end
    if dash:
        seg = 12
        gap = 8
        dx = x2 - x1
        dy = y2 - y1
        dist = math.hypot(dx, dy)
        if dist == 0:
            return
        ux = dx / dist
        uy = dy / dist
        t = 0
        while t < dist - head_len:
            t2 = min(t + seg, dist - head_len)
            sx, sy = x1 + ux * t, y1 + uy * t
            ex, ey = x1 + ux * t2, y1 + uy * t2
            draw.line((sx, sy, ex, ey), fill=fill, width=width)
            t += seg + gap
    else:
        draw.line((x1, y1, x2, y2), fill=fill, width=width)

    ang = math.atan2(y2 - y1, x2 - x1)
    left = (x2 - head_len * math.cos(ang) + head_w * math.sin(ang),
            y2 - head_len * math.sin(ang) - head_w * math.cos(ang))
    right = (x2 - head_len * math.cos(ang) - head_w * math.sin(ang),
             y2 - head_len * math.sin(ang) + head_w * math.cos(ang))
    draw.polygon([end, left, right], fill=fill)


# Palette
GREEN = (214, 233, 221)
GRAY = (244, 244, 244)
BLUE = (184, 212, 237)
ORANGE = (248, 203, 151)
PURPLE = (223, 215, 236)
WHITE = (255, 255, 255)
LINE = (57, 57, 57)
ACCENT_BLUE = (83, 120, 215)

# Title and underline
TITLE = font(FONT_BOLD, 31)
    draw.text((20, 14), "LearnWeave 总体架构", font=TITLE, fill=(0, 0, 0))
draw.line((18, 58, 580, 58), fill=ACCENT_BLUE, width=3)

# Outer dashed frame
outer = (155, 96, 1596, 859)
draw_rect(outer, fill=None, outline=LINE, width=3, dashed=True)

# Top feedback box
feedback = (440, 109, 1040, 147)
draw_rect(feedback, fill=BLUE, outline=LINE, width=3)
draw_centered_text(feedback, "用户反馈", font(FONT_BOLD, 20))

# Layer geometry
label_x1, label_x2 = 0, 121
content_x1, content_x2 = 155, 1596

layers = [
    (160, 283, "体验层", "学习者工作台：建档与诊断 | 学习资源 | 错题巩固 | 学习报告 | 知识管理 | 模型配置", 24),
    (307, 430, "服务层", "FastAPI /api/v1 | JWT/CSRF | 任务 API | SSE 状态事件 | 领域与题库管理", 23),
    (451, 627, "Agent\n运行层", None, None),
    (650, 848, "数据与\n模型层", None, None),
]

LABEL_FONT = font(FONT_BOLD, 27)
LABEL_FONT_SMALL = font(FONT_BOLD, 25)
CONTENT_FONT_1 = font(FONT_REG, 23)
CONTENT_FONT_2 = font(FONT_REG, 22)
SMALL_FONT = font(FONT_REG, 18)
SMALL_BOLD = font(FONT_BOLD, 18)

for y1, y2, label, content, csize in layers:
    # label block
    draw_rect((label_x1, y1, label_x2, y2), fill=GREEN, outline=LINE, width=3)
    lf = LABEL_FONT if "\n" not in label else LABEL_FONT_SMALL
    draw_centered_text((label_x1, y1, label_x2, y2), label, lf)

    # content panel
    draw_rect((content_x1, y1, content_x2, y2), fill=GRAY, outline=LINE, width=3)
    if content:
        f = fit_font(content, FONT_REG, csize, 18, content_x2 - content_x1 - 120)
        draw_centered_text((content_x1, y1, content_x2, y2), content, f)

# Main agent chain box
agent_box = (305, 486, 1049, 592)
draw_rect(agent_box, fill=ORANGE, outline=LINE, width=3)
agent_title_font = font(FONT_BOLD, 21)
agent_chain_font = fit_font("任务准备 → 画像分析 → 知识检索 → 生成 → 审核 → 决策", FONT_REG, 24, 18, 700)
draw_centered_text((agent_box[0] + 18, agent_box[1] + 8, agent_box[2] - 18, agent_box[1] + 42), "LangGraph: build_learning_graph()", agent_title_font)
draw_centered_text((agent_box[0] + 18, agent_box[1] + 36, agent_box[2] - 18, agent_box[3] - 8), "任务准备 → 画像分析 → 知识检索 → 生成 → 审核 → 决策", agent_chain_font)

# Tutoring agent box
teach_box = (1180, 500, 1446, 584)
draw_rect(teach_box, fill=ORANGE, outline=LINE, width=3)
draw_centered_text(teach_box, "Tutoring Agent\n反馈解释与触发", font(FONT_REG, 20), spacing=3)

# Data / model bottom boxes
mysql = (240, 690, 855, 844)
chroma = (890, 690, 1132, 844)
openai = (1175, 690, 1525, 844)

draw_rect(mysql, fill=BLUE, outline=LINE, width=3)
draw_rect(chroma, fill=BLUE, outline=LINE, width=3)
draw_rect(openai, fill=PURPLE, outline=LINE, width=3, dashed=True)

# MySQL internals
mysql_title = font(FONT_BOLD, 20)
draw_centered_text((mysql[0], mysql[1] + 2, mysql[2], mysql[1] + 30), "MySQL", mysql_title)
inner_fill = WHITE
inner_outline = LINE
small_boxes = [
    (283, 732, 383, 760, "学习者"),
    (410, 732, 510, 760, "题库"),
    (537, 732, 637, 760, "任务"),
    (664, 732, 764, 760, "反馈"),
    (283, 770, 383, 798, "画像"),
    (410, 770, 510, 798, "知识点"),
    (537, 770, 637, 798, "资源"),
    (664, 770, 764, 798, "报表"),
]
for x1, y1, x2, y2, t in small_boxes:
    draw_rect((x1, y1, x2, y2), fill=inner_fill, outline=inner_outline, width=2)
    draw_centered_text((x1, y1, x2, y2), t, font(FONT_REG, 16))

bar = (300, 807, 780, 835)
draw_rect(bar, fill=WHITE, outline=inner_outline, width=2)
draw_centered_text(bar, "业务事实、审核摘要、学习报告", font(FONT_REG, 17))

# ChromaDB internals
draw_centered_text((chroma[0], chroma[1] + 2, chroma[2], chroma[1] + 30), "ChromaDB", mysql_title)
inner = (925, 742, 1097, 798)
draw_rect(inner, fill=WHITE, outline=LINE, width=2)
draw_centered_text(inner, "active Candidate\n索引", font(FONT_REG, 18))

# OpenAI-compatible internals
draw_centered_text((openai[0], openai[1] + 2, openai[2], openai[1] + 30), "OpenAI-compatible", font(FONT_REG, 18))
open_boxes = [
    (1200, 734, 1272, 762, "生成"),
    (1290, 734, 1362, 762, "主审"),
    (1380, 734, 1452, 762, "副审"),
    (1230, 774, 1422, 804, "Embedding"),
]
for x1, y1, x2, y2, t in open_boxes:
    draw_rect((x1, y1, x2, y2), fill=WHITE, outline=LINE, width=2)
    draw_centered_text((x1, y1, x2, y2), t, font(FONT_REG, 16))

# Arrows between main chain and feedback / tutoring
# feedback -> tutoring (orthogonal)
draw.line((740, 147, 1313, 147), fill=LINE, width=4)
draw_arrow((1313, 147), (1313, 500), fill=LINE, width=4)
# tutoring -> main chain
arrow_start = (1180, 542)
arrow_end = (1049, 542)
draw_arrow(arrow_start, arrow_end, fill=LINE, width=4)

# Vertical flow arrows between layers
# feedback to layer 1 area
arrow_start = (740, 147)
arrow_end = (740, 160)
draw_arrow(arrow_start, arrow_end, fill=LINE, width=4)
# layer 1 -> layer 2
arrow_start = (740, 283)
arrow_end = (740, 307)
draw_arrow(arrow_start, arrow_end, fill=LINE, width=4)
# layer 2 -> layer 3
arrow_start = (740, 430)
arrow_end = (740, 486)
draw_arrow(arrow_start, arrow_end, fill=LINE, width=4)

# Data support arrows up into main agent box
arrow_start = (548, 690)
arrow_end = (548, 592)
draw_arrow(arrow_start, arrow_end, fill=LINE, width=4)

arrow_start = (1010, 690)
arrow_end = (920, 592)
draw_arrow(arrow_start, arrow_end, fill=LINE, width=4)

arrow_start = (1345, 690)
arrow_end = (1035, 592)
draw_arrow(arrow_start, arrow_end, fill=LINE, width=4)

# Small top connector line from user feedback box to tutoring box arrow start
# (makes the loop visually obvious)
# no extra marker needed

img.save(OUT)
print(OUT)

