#!/usr/bin/env python3
"""校验云枢智联（CloudNexus）测试知识库的体量、PDF可提取性、切分估计与评估集一致性。"""

from __future__ import annotations

import json
import pathlib
import re
import sys

import fitz

SCRIPT_DIR = pathlib.Path(__file__).resolve().parent
KB_ROOT = SCRIPT_DIR.parent
DOCS_DIR = KB_ROOT / "documents"
EVAL_PATH = KB_ROOT / "eval" / "eval-set.json"

CHUNK_SIZE = 500
CHUNK_OVERLAP = 80
MAX_PARSE_CHARS = 200_000
MAX_FILE_BYTES = 20 * 1024 * 1024
FENCE = "`" * 3


def simulate_semantic_chunks(text: str) -> list[str]:
    lines = text.splitlines()
    segs: list[str] = []
    cur = ""
    i = 0
    while i < len(lines):
        tr = lines[i].strip()
        if tr.startswith(FENCE):
            if cur:
                segs.append(cur)
                cur = ""
            blk = [lines[i]]
            i += 1
            while i < len(lines):
                blk.append(lines[i])
                if lines[i].strip().startswith(FENCE):
                    break
                i += 1
            joined = "\n".join(blk)
            for k in range(0, len(joined), CHUNK_SIZE):
                segs.append(joined[k : k + CHUNK_SIZE])
            i += 1
            continue
        if tr.startswith("|") and i + 1 < len(lines) and "|" in lines[i + 1]:
            if cur:
                segs.append(cur)
                cur = ""
            tlines = []
            while i < len(lines) and lines[i].strip().startswith("|"):
                tlines.append(lines[i].strip())
                i += 1
            hdr = "\n".join(tlines[:2]) if len(tlines) > 1 else tlines[0]
            cb = hdr
            for row in tlines[2:]:
                if len(cb) + 1 + len(row) > CHUNK_SIZE and cb != hdr:
                    segs.append(cb)
                    cb = hdr
                cb += "\n" + row
            segs.append(cb)
            continue
        if re.match(r"^#{1,6}\s+", tr):
            if cur:
                segs.append(cur)
                cur = ""
            segs.append(tr)
            i += 1
            continue
        if not tr:
            if cur:
                segs.append(cur)
                cur = ""
            i += 1
            continue
        out, buf = [], []
        for ch in tr:
            buf.append(ch)
            if ch in "。！？.!?":
                out.append("".join(buf).strip())
                buf = []
        if buf:
            out.append("".join(buf).strip())
        for sent in (x for x in out if x):
            if len(cur) + len(sent) + 1 > CHUNK_SIZE and cur:
                segs.append(cur)
                cur = ""
            cur = (cur + " " + sent).strip() if cur else sent
        i += 1
    if cur:
        segs.append(cur)

    chunks: list[str] = []
    c = ""
    for seg in segs:
        if len(c) + len(seg) + 1 > CHUNK_SIZE and c:
            chunks.append(c)
            c = c[-CHUNK_OVERLAP:] if len(c) > CHUNK_OVERLAP else c
        c = (c + "\n" + seg) if c else seg
    if c:
        chunks.append(c)
    return chunks


def main() -> None:
    if not DOCS_DIR.is_dir():
        sys.exit(f"Missing {DOCS_DIR}")

    extracted_texts: dict[str, str] = {}
    ext_counts: dict[str, int] = {".md": 0, ".pdf": 0, ".txt": 0}
    total_chars = 0
    total_chunks = 0
    total_bytes = 0
    pdf_pages_total = 0
    chunk_by_doc: list[tuple[str, int, int]] = []

    for p in sorted(DOCS_DIR.iterdir()):
        if not p.is_file():
            continue
        size = p.stat().st_size
        if size > MAX_FILE_BYTES:
            raise AssertionError(f"{p.name} exceeds 20MB limit ({size} bytes)")
        total_bytes += size
        ext = p.suffix.lower()
        ext_counts[ext] = ext_counts.get(ext, 0) + 1

        if ext == ".pdf":
            pdf = fitz.open(p)
            page_texts = [pg.get_text() for pg in pdf]
            pdf_pages_total += len(page_texts)
            for idx, pg_txt in enumerate(page_texts, start=1):
                non_ws = len("".join(pg_txt.split()))
                if non_ws < 40:
                    raise AssertionError(f"PDF {p.name} page {idx} has <40 meaningful chars ({non_ws})")
            txt = "\n".join(page_texts)
            pdf.close()
        else:
            txt = p.read_text(encoding="utf-8")

        if len(txt) > MAX_PARSE_CHARS:
            raise AssertionError(f"{p.name} exceeds 200,000 max-parse-chars ({len(txt)})")

        extracted_texts[p.name] = txt
        chunks = simulate_semantic_chunks(txt)
        total_chars += len(txt)
        total_chunks += len(chunks)
        chunk_by_doc.append((p.name, len(txt), len(chunks)))

    print("=== Corpus Summary ===")
    print(f"Total files      : {len(extracted_texts)} (.md={ext_counts.get('.md',0)}, .pdf={ext_counts.get('.pdf',0)} [{pdf_pages_total} pages], .txt={ext_counts.get('.txt',0)})")
    print(f"Total disk size  : {total_bytes / 1024 / 1024:.2f} MB")
    print(f"Extracted chars  : {total_chars:,}")
    print(f"Estimated chunks : {total_chunks:,} (chunkSize={CHUNK_SIZE}, overlap={CHUNK_OVERLAP})")

    chunk_by_doc.sort(key=lambda x: x[2], reverse=True)
    print("Top 5 largest docs by chunk count:")
    for name, chars, n_chunks in chunk_by_doc[:5]:
        print(f"  - {name}: {chars:,} chars, ~{n_chunks} chunks")

    # 校验 eval-set.json
    eval_data = json.loads(EVAL_PATH.read_text(encoding="utf-8"))
    queries = eval_data["queries"]
    seen_ids: set[str] = set()
    cat_counts: dict[str, int] = {}
    diff_counts: dict[str, int] = {}
    missing_chunk_hits: list[str] = []

    for q in queries:
        qid = q["id"]
        if qid in seen_ids:
            raise AssertionError(f"Duplicate query id: {qid}")
        seen_ids.add(qid)
        cat_counts[q["category"]] = cat_counts.get(q["category"], 0) + 1
        diff_counts[q["difficulty"]] = diff_counts.get(q["difficulty"], 0) + 1

        expected_docs = q["expectedDocuments"]
        if not expected_docs:
            continue
        combined_norm = ""
        for doc_name in expected_docs:
            if doc_name not in extracted_texts:
                raise AssertionError(f"{qid} missing expectedDocument: {doc_name}")
            combined_norm += "\n" + re.sub(r"\s+", " ", extracted_texts[doc_name])

        for kw in q["expectedChunks"]:
            kw_norm = re.sub(r"\s+", " ", kw)
            if kw_norm.lower() not in combined_norm.lower():
                missing_chunk_hits.append(f"{qid}: keyword {kw!r} not found in {expected_docs}")

    if missing_chunk_hits:
        print("\n[FAIL] Unmatched expectedChunks keywords:")
        for err in missing_chunk_hits:
            print("  ", err)
        sys.exit(1)

    print("\n=== Eval Set Summary ===")
    print(f"Total queries    : {len(queries)} (all expectedDocuments & expectedChunks verified!)")
    print(f"By category      : {json.dumps(cat_counts, ensure_ascii=False)}")
    print(f"By difficulty    : {json.dumps(diff_counts, ensure_ascii=False)}")


if __name__ == "__main__":
    main()
