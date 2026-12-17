#!/usr/bin/env python3
"""生成云枢智联（CloudNexus）标准大型测试知识库全部文档（.md / .pdf / .txt）。"""

from __future__ import annotations

import pathlib
import sys

SCRIPT_DIR = pathlib.Path(__file__).resolve().parent
KB_ROOT = SCRIPT_DIR.parent
DOCS_DIR = KB_ROOT / "documents"

sys.path.insert(0, str(SCRIPT_DIR))

from kb_content_a import DOCUMENTS_A
from kb_content_b import DOCUMENTS_B
from kb_content_c import DOCUMENTS_C
from kb_content_d import DOCUMENTS_D
from kb_content_e import DOCUMENTS_E
from kb_content_f import DOCUMENTS_F
from kb_content_g import DOCUMENTS_G
from kb_content_h import DOCUMENTS_H
from kb_content_i import DOCUMENTS_I
from kb_content_j import DOCUMENTS_J
from kb_content_k import DOCUMENTS_K
from pdf_renderer import render_markdown_to_pdf


ALL_DOCUMENTS: list[dict] = (
    DOCUMENTS_A
    + DOCUMENTS_B
    + DOCUMENTS_C
    + DOCUMENTS_D
    + DOCUMENTS_E
    + DOCUMENTS_F
    + DOCUMENTS_G
    + DOCUMENTS_H
    + DOCUMENTS_I
    + DOCUMENTS_J
    + DOCUMENTS_K
)


def main() -> None:
    DOCS_DIR.mkdir(parents=True, exist_ok=True)
    # 清理旧产物防止残留
    for existing in DOCS_DIR.iterdir():
        if existing.is_file():
            existing.unlink()

    counts = {"md": 0, "pdf": 0, "txt": 0}
    total_chars = 0

    for doc in ALL_DOCUMENTS:
        filename = doc["filename"]
        kind = doc["kind"]
        content = doc["content"].strip() + "\n"
        out_path = DOCS_DIR / filename

        if kind in ("md", "txt"):
            out_path.write_text(content, encoding="utf-8")
            counts[kind] += 1
            total_chars += len(content)
        elif kind == "pdf":
            pages = render_markdown_to_pdf(
                markdown_text=content,
                output_path=out_path,
                header_title=doc["title"],
                doc_code=doc["doc_code"],
            )
            counts["pdf"] += 1
            total_chars += len(content)
            print(f"[PDF] {filename} -> {pages} pages, {out_path.stat().st_size:,} bytes")
        else:
            raise ValueError(f"Unsupported doc kind: {kind}")

    print(
        f"\nGenerated {len(ALL_DOCUMENTS)} documents in {DOCS_DIR}\n"
        f"  .md : {counts['md']}\n"
        f"  .pdf: {counts['pdf']}\n"
        f"  .txt: {counts['txt']}\n"
        f"  Source text chars: {total_chars:,}"
    )


if __name__ == "__main__":
    main()
