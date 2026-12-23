#!/usr/bin/env python3
"""
Fixed GeoSweep LLM Corpus & Markdown Mirror Generator (Fixes TR-044).
- Properly converts HTML <table>/<thead>/<tbody>/<tr>/<th>/<td> into clean GitHub-Flavored Markdown tables.
- Strips embedded 'Edit this page on GitHub' / 'Report a docs issue' nav-bar clutter from mid-article output.
- Emits site/docs/*.md mirrors and site/llms-full.txt cleanly.
"""
from html.parser import HTMLParser
from pathlib import Path
import re

REPO_ROOT = Path(__file__).resolve().parent.parent
SITE_DIR = REPO_ROOT / "site"
DOCS_DIR = SITE_DIR / "docs"


class CleanArticleMarkdownExtractor(HTMLParser):
    def __init__(self) -> None:
        super().__init__(convert_charrefs=True)
        self.in_article = False
        self.depth = 0
        self.skip_depth = 0
        self.chunks: list[str] = []
        self.in_table = False
        self.table_rows: list[list[str]] = []
        self.cur_row: list[str] | None = None
        self.cur_cell: list[str] | None = None

    def handle_starttag(self, tag: str, attrs: list[tuple[str, str | None]]) -> None:
        tag = tag.lower()
        attr_map = {k.lower(): (v or "") for k, v in attrs}
        cls = attr_map.get("class", "")

        if not self.in_article:
            if tag == "article" and "doc-article" in cls:
                self.in_article = True
                self.depth = 1
            return

        self.depth += 1
        if self.skip_depth > 0:
            self.skip_depth += 1
            return

        # Skip embedded GitHub edit / issue footer bars or script/style nodes
        if tag in ("script", "style", "nav") or any(k in cls for k in ("doc-edit-bar", "edit-bar", "doc-actions", "copy-btn")):
            self.skip_depth = 1
            return

        if tag == "table":
            self.in_table = True
            self.table_rows = []
            return
        if self.in_table:
            if tag == "tr":
                self.cur_row = []
            elif tag in ("th", "td"):
                self.cur_cell = []
            return

        if tag in ("h1", "h2", "h3", "h4"):
            self.chunks.append("\n\n" + "#" * int(tag[1]) + " ")
        elif tag == "li":
            self.chunks.append("\n- ")
        elif tag == "pre":
            self.chunks.append("\n\n```text\n")
        elif tag == "code":
            self.chunks.append("`")
        elif tag == "p":
            self.chunks.append("\n\n")

    def handle_endtag(self, tag: str) -> None:
        tag = tag.lower()
        if not self.in_article:
            return

        if self.skip_depth > 0:
            self.skip_depth -= 1
            self.depth -= 1
            if self.depth <= 0:
                self.in_article = False
            return

        if self.in_table:
            if tag in ("th", "td") and self.cur_cell is not None and self.cur_row is not None:
                text = re.sub(r"\s+", " ", "".join(self.cur_cell)).strip().replace("|", "\\|")
                self.cur_row.append(text)
                self.cur_cell = None
            elif tag == "tr" and self.cur_row is not None:
                if any(self.cur_row):
                    self.table_rows.append(self.cur_row)
                self.cur_row = None
            elif tag == "table":
                self.in_table = False
                if self.table_rows:
                    col_count = max(len(r) for r in self.table_rows)
                    norm = [r + [""] * (col_count - len(r)) for r in self.table_rows]
                    lines = ["\n\n| " + " | ".join(norm[0]) + " |"]
                    lines.append("| " + " | ".join(["---"] * col_count) + " |")
                    for row in norm[1:]:
                        lines.append("| " + " | ".join(row) + " |")
                    self.chunks.append("\n".join(lines) + "\n\n")
                self.table_rows = []
            self.depth -= 1
            if self.depth <= 0:
                self.in_article = False
            return

        if tag == "pre":
            self.chunks.append("\n```\n\n")
        elif tag == "code":
            self.chunks.append("`")
        elif tag in ("h1", "h2", "h3", "h4", "ul", "ol"):
            self.chunks.append("\n")

        self.depth -= 1
        if self.depth <= 0:
            self.in_article = False

    def handle_data(self, data: str) -> None:
        if not self.in_article or self.skip_depth > 0:
            return
        # Strip stray inline GitHub edit chrome if not wrapped in a named class
        stripped = data.strip()
        if stripped in ("Edit this page on GitHub", "Report a docs issue", "Report a documentation issue"):
            return
        if self.in_table:
            if self.cur_cell is not None:
                self.cur_cell.append(data)
            return
        self.chunks.append(data)


def main() -> None:
    full_sections = ["# GeoSweep Full Documentation Corpus\n"]
    count = 0
    html_files = sorted(DOCS_DIR.glob("*.html"))
    if not html_files:
        raise SystemExit(f"ERROR: No docs HTML files found under {DOCS_DIR}")
    for html_file in html_files:
        parser = CleanArticleMarkdownExtractor()
        parser.feed(html_file.read_text(encoding="utf-8"))
        raw = "".join(parser.chunks)
        # Clean stray bullet separators left behind by stripped edit bars
        raw = re.sub(r"\n\s*[•·]\s*\n", "\n", raw)
        md_text = re.sub(r"\n{3,}", "\n\n", raw).strip() + "\n"
        html_file.with_suffix(".md").write_text(md_text, encoding="utf-8")
        full_sections.append(f"\n---\nSource: https://geosweep.app/docs/{html_file.name}\n\n{md_text}")
        count += 1

    (SITE_DIR / "llms-full.txt").write_text("\n".join(full_sections), encoding="utf-8")
    print(f"Generated clean llms-full.txt and {count} Markdown mirrors with GFM tables.")


if __name__ == "__main__":
    main()
