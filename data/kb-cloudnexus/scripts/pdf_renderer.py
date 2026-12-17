"""ReportLab 中文多页 PDF 渲染器，用于生成带页眉页脚、页码与跨页表格的正式测试文档。"""

from __future__ import annotations

import html
import os
import re
from pathlib import Path
from typing import Iterable

from reportlab.lib import colors
from reportlab.lib.pagesizes import A4
from reportlab.lib.styles import ParagraphStyle
from reportlab.lib.units import mm
from reportlab.pdfbase import pdfmetrics
from reportlab.pdfbase.ttfonts import TTFont
from reportlab.platypus import (
    PageBreak,
    Paragraph,
    SimpleDocTemplate,
    Spacer,
    Table,
    TableStyle,
)

_FONTS_REGISTERED = False


def register_chinese_fonts() -> None:
    """注册 Windows 中文字体，保证 Apache PDFBox 与 PyMuPDF 均可无损提取中文。"""
    global _FONTS_REGISTERED
    if _FONTS_REGISTERED:
        return
    fonts_dir = Path(r"C:\Windows\Fonts")
    simhei = fonts_dir / "simhei.ttf"
    simsun = fonts_dir / "simsun.ttc"
    simkai = fonts_dir / "simkai.ttf"

    if simhei.exists():
        pdfmetrics.registerFont(TTFont("CN-Sans-Bold", str(simhei)))
    if simsun.exists():
        pdfmetrics.registerFont(TTFont("CN-Serif", str(simsun), subfontIndex=0))
    elif simhei.exists():
        pdfmetrics.registerFont(TTFont("CN-Serif", str(simhei)))
    if simkai.exists():
        pdfmetrics.registerFont(TTFont("CN-Quote", str(simkai)))
    elif simsun.exists():
        pdfmetrics.registerFont(TTFont("CN-Quote", str(simsun), subfontIndex=0))
    _FONTS_REGISTERED = True


def _build_styles() -> dict[str, ParagraphStyle]:
    register_chinese_fonts()
    return {
        "doc_title": ParagraphStyle(
            "DocTitle",
            fontName="CN-Sans-Bold",
            fontSize=17,
            leading=24,
            spaceAfter=8,
            textColor=colors.HexColor("#102A43"),
        ),
        "meta": ParagraphStyle(
            "DocMeta",
            fontName="CN-Serif",
            fontSize=9.5,
            leading=14,
            spaceAfter=6,
            textColor=colors.HexColor("#334E68"),
        ),
        "h1": ParagraphStyle(
            "H1",
            fontName="CN-Sans-Bold",
            fontSize=13.5,
            leading=19,
            spaceBefore=12,
            spaceAfter=6,
            textColor=colors.HexColor("#102A43"),
        ),
        "h2": ParagraphStyle(
            "H2",
            fontName="CN-Sans-Bold",
            fontSize=11.5,
            leading=16.5,
            spaceBefore=9,
            spaceAfter=4,
            textColor=colors.HexColor("#1E3A5F"),
        ),
        "h3": ParagraphStyle(
            "H3",
            fontName="CN-Sans-Bold",
            fontSize=10.5,
            leading=15,
            spaceBefore=6,
            spaceAfter=3,
            textColor=colors.HexColor("#243B53"),
        ),
        "body": ParagraphStyle(
            "Body",
            fontName="CN-Serif",
            fontSize=10,
            leading=15.5,
            spaceAfter=5,
            textColor=colors.HexColor("#1F2933"),
        ),
        "bullet": ParagraphStyle(
            "Bullet",
            fontName="CN-Serif",
            fontSize=9.8,
            leading=15,
            leftIndent=14,
            firstLineIndent=-9,
            spaceAfter=3.5,
            textColor=colors.HexColor("#1F2933"),
        ),
        "callout": ParagraphStyle(
            "Callout",
            fontName="CN-Quote",
            fontSize=9.8,
            leading=15,
            leftIndent=8,
            rightIndent=8,
            spaceBefore=4,
            spaceAfter=6,
            textColor=colors.HexColor("#5C1D0C"),
        ),
        "code": ParagraphStyle(
            "Code",
            fontName="CN-Serif",
            fontSize=8.8,
            leading=13,
            leftIndent=8,
            rightIndent=8,
            spaceBefore=4,
            spaceAfter=6,
            textColor=colors.HexColor("#102A43"),
        ),
        "th": ParagraphStyle(
            "TableHeader",
            fontName="CN-Sans-Bold",
            fontSize=8.8,
            leading=12.5,
            textColor=colors.white,
        ),
        "td": ParagraphStyle(
            "TableCell",
            fontName="CN-Serif",
            fontSize=8.6,
            leading=12.2,
            textColor=colors.HexColor("#1F2933"),
        ),
    }


def _inline_format(text: str) -> str:
    """将常见 Markdown 行内标记转成 ReportLab 安全的 HTML 文本。"""
    escaped = html.escape(text, quote=False)
    escaped = re.sub(r"`([^`]+)`", r'<font name="CN-Sans-Bold">\1</font>', escaped)
    escaped = re.sub(r"\*\*([^*]+)\*\*", r'<font name="CN-Sans-Bold">\1</font>', escaped)
    return escaped


def _compute_col_widths(rows: list[list[str]], avail_width: float) -> list[float]:
    if not rows:
        return []
    cols = len(rows[0])
    weights = [1.0] * cols
    for row in rows[:20]:
        for idx, cell in enumerate(row[:cols]):
            length = max(len(str(cell)), 3)
            weights[idx] = max(weights[idx], min(float(length), 36.0))
    total = sum(weights) or 1.0
    widths = [avail_width * (w / total) for w in weights]
    min_w = 22 * mm
    if cols * min_w < avail_width:
        adjusted = [max(w, min_w) for w in widths]
        scale = avail_width / sum(adjusted)
        widths = [w * scale for w in adjusted]
    return widths


def _make_table(table_lines: list[str], styles: dict[str, ParagraphStyle], avail_width: float) -> Table:
    parsed_rows: list[list[str]] = []
    for raw in table_lines:
        stripped = raw.strip().strip("|")
        cells = [c.strip() for c in stripped.split("|")]
        if all(re.fullmatch(r"[:\- ]+", c or "-") for c in cells):
            continue
        parsed_rows.append(cells)

    if not parsed_rows:
        return Spacer(1, 1)  # type: ignore[return-value]

    col_count = max(len(r) for r in parsed_rows)
    normalized: list[list[str]] = [r + [""] * (col_count - len(r)) for r in parsed_rows]
    col_widths = _compute_col_widths(normalized, avail_width)

    flow_rows: list[list[Paragraph]] = []
    for r_idx, row in enumerate(normalized):
        cell_style = styles["th"] if r_idx == 0 else styles["td"]
        flow_rows.append([Paragraph(_inline_format(c), cell_style) for c in row])

    tbl = Table(flow_rows, colWidths=col_widths, repeatRows=1)
    tbl.setStyle(
        TableStyle(
            [
                ("BACKGROUND", (0, 0), (-1, 0), colors.HexColor("#1E3A5F")),
                ("ROWBACKGROUNDS", (0, 1), (-1, -1), [colors.white, colors.HexColor("#F4F7FA")]),
                ("GRID", (0, 0), (-1, -1), 0.45, colors.HexColor("#CBD5E1")),
                ("VALIGN", (0, 0), (-1, -1), "TOP"),
                ("TOPPADDING", (0, 0), (-1, -1), 4.5),
                ("BOTTOMPADDING", (0, 0), (-1, -1), 4.5),
                ("LEFTPADDING", (0, 0), (-1, -1), 5),
                ("RIGHTPADDING", (0, 0), (-1, -1), 5),
            ]
        )
    )
    return tbl


def _make_callout(lines: list[str], styles: dict[str, ParagraphStyle], avail_width: float) -> Table:
    body_html = "<br/>".join(_inline_format(line.lstrip("> ").strip()) for line in lines)
    p = Paragraph(body_html, styles["callout"])
    box = Table([[p]], colWidths=[avail_width])
    box.setStyle(
        TableStyle(
            [
                ("BACKGROUND", (0, 0), (-1, -1), colors.HexColor("#FFF7ED")),
                ("LINEBEFORE", (0, 0), (0, -1), 3.0, colors.HexColor("#C2410C")),
                ("BOX", (0, 0), (-1, -1), 0.4, colors.HexColor("#FDBA74")),
                ("TOPPADDING", (0, 0), (-1, -1), 6),
                ("BOTTOMPADDING", (0, 0), (-1, -1), 6),
                ("LEFTPADDING", (0, 0), (-1, -1), 9),
                ("RIGHTPADDING", (0, 0), (-1, -1), 9),
            ]
        )
    )
    return box


def render_markdown_to_pdf(
    markdown_text: str,
    output_path: Path,
    header_title: str,
    doc_code: str,
    footer_note: str = "云枢智联科技有限公司 · 官方测试知识库文档",
) -> int:
    """将结构化 Markdown 渲染为多页中文 PDF，并返回生成页数。"""
    styles = _build_styles()
    output_path.parent.mkdir(parents=True, exist_ok=True)

    left_margin = 18 * mm
    right_margin = 18 * mm
    top_margin = 22 * mm
    bottom_margin = 20 * mm
    avail_width = A4[0] - left_margin - right_margin

    doc = SimpleDocTemplate(
        str(output_path),
        pagesize=A4,
        leftMargin=left_margin,
        rightMargin=right_margin,
        topMargin=top_margin,
        bottomMargin=bottom_margin,
        title=header_title,
        author="CloudNexus Documentation Team",
    )

    story: list = []
    lines = markdown_text.strip().splitlines()
    i = 0
    in_code = False
    code_lines: list[str] = []

    while i < len(lines):
        line = lines[i]
        stripped = line.strip()

        if stripped.startswith("```"):
            if not in_code:
                in_code = True
                code_lines = []
            else:
                in_code = False
                code_html = "<br/>".join(html.escape(c) or "&nbsp;" for c in code_lines)
                code_tbl = Table([[Paragraph(code_html, styles["code"])]], colWidths=[avail_width])
                code_tbl.setStyle(
                    TableStyle(
                        [
                            ("BACKGROUND", (0, 0), (-1, -1), colors.HexColor("#F1F5F9")),
                            ("BOX", (0, 0), (-1, -1), 0.4, colors.HexColor("#CBD5E1")),
                            ("TOPPADDING", (0, 0), (-1, -1), 5),
                            ("BOTTOMPADDING", (0, 0), (-1, -1), 5),
                            ("LEFTPADDING", (0, 0), (-1, -1), 8),
                            ("RIGHTPADDING", (0, 0), (-1, -1), 8),
                        ]
                    )
                )
                story.append(code_tbl)
                story.append(Spacer(1, 5))
            i += 1
            continue

        if in_code:
            code_lines.append(line)
            i += 1
            continue

        if stripped == "---PAGEBREAK---":
            story.append(PageBreak())
            i += 1
            continue

        if not stripped:
            i += 1
            continue

        # Markdown 表格块
        if stripped.startswith("|") and i + 1 < len(lines) and "|" in lines[i + 1]:
            tbl_lines: list[str] = []
            while i < len(lines) and lines[i].strip().startswith("|"):
                tbl_lines.append(lines[i])
                i += 1
            story.append(Spacer(1, 3))
            story.append(_make_table(tbl_lines, styles, avail_width))
            story.append(Spacer(1, 6))
            continue

        # 引用/提示框
        if stripped.startswith(">"):
            q_lines: list[str] = []
            while i < len(lines) and lines[i].strip().startswith(">"):
                q_lines.append(lines[i])
                i += 1
            story.append(_make_callout(q_lines, styles, avail_width))
            story.append(Spacer(1, 4))
            continue

        # 标题层级
        if stripped.startswith("# "):
            story.append(Paragraph(_inline_format(stripped[2:].strip()), styles["doc_title"]))
            i += 1
            continue
        if stripped.startswith("## "):
            story.append(Paragraph(_inline_format(stripped[3:].strip()), styles["h1"]))
            i += 1
            continue
        if stripped.startswith("### "):
            story.append(Paragraph(_inline_format(stripped[4:].strip()), styles["h2"]))
            i += 1
            continue
        if stripped.startswith("#### "):
            story.append(Paragraph(_inline_format(stripped[5:].strip()), styles["h3"]))
            i += 1
            continue

        # 无序/有序列表
        if re.match(r"^([-*]|\d+\.)\s+", stripped):
            bullet_text = re.sub(r"^([-*])\s+", "• ", stripped)
            story.append(Paragraph(_inline_format(bullet_text), styles["bullet"]))
            i += 1
            continue

        # 普通段落：合并连续非空普通行
        para_parts = [stripped]
        i += 1
        while i < len(lines):
            nxt = lines[i].strip()
            if (
                not nxt
                or nxt.startswith("#")
                or nxt.startswith(">")
                or nxt.startswith("|")
                or nxt.startswith("```")
                or nxt == "---PAGEBREAK---"
                or re.match(r"^([-*]|\d+\.)\s+", nxt)
            ):
                break
            para_parts.append(nxt)
            i += 1
        story.append(Paragraph(_inline_format(" ".join(para_parts)), styles["body"]))

    page_count_box = [0]

    def draw_header_footer(canvas, doc_obj):
        register_chinese_fonts()
        page_num = canvas.getPageNumber()
        page_count_box[0] = max(page_count_box[0], page_num)
        canvas.saveState()
        canvas.setFont("CN-Serif", 8.5)
        canvas.setFillColor(colors.HexColor("#486581"))
        # 页眉
        canvas.drawString(left_margin, A4[1] - 13 * mm, f"{header_title}")
        canvas.drawRightString(A4[0] - right_margin, A4[1] - 13 * mm, f"文档编号：{doc_code}")
        canvas.setStrokeColor(colors.HexColor("#CBD5E1"))
        canvas.setLineWidth(0.5)
        canvas.line(left_margin, A4[1] - 15.5 * mm, A4[0] - right_margin, A4[1] - 15.5 * mm)
        # 页脚
        canvas.line(left_margin, 14.5 * mm, A4[0] - right_margin, 14.5 * mm)
        canvas.drawString(left_margin, 10.5 * mm, footer_note)
        canvas.drawRightString(A4[0] - right_margin, 10.5 * mm, f"第 {page_num} 页")
        canvas.restoreState()

    doc.build(story, onFirstPage=draw_header_footer, onLaterPages=draw_header_footer)
    return page_count_box[0]
