#!/usr/bin/env python3
"""
GeoSweep LLM Corpus & Markdown Mirror Generator (AUD-30).
- Converts HTML tables into GFM tables while preserving inline <code> backticks and <a href> links.
- Preserves ordered lists (<ol> -> 1., 2., ...), unordered lists (<ul> -> - ), and headings h1-h6.
- Strips embedded GitHub edit/issue chrome including 'View this page on GitHub'.
- Emits site/docs/*.md mirrors and site/llms-full.txt (including core trust pages).
"""
from html.parser import HTMLParser
from pathlib import Path
import re

REPO_ROOT = Path(__file__).resolve().parent.parent
SITE_DIR = REPO_ROOT / "site"
DOCS_DIR = SITE_DIR / "docs"
CORE_TRUST_PAGES = (
    "index.html",
    "features.html",
    "catalog.html",
    "beta.html",
    "privacy.html",
    "security.html",
    "terms.html",
    "notices.html",
)
STRIP_CHROME = {
    "Edit this page on GitHub",
    "View this page on GitHub",
    "Report a docs issue",
    "Report a documentation issue",
}


class CleanArticleMarkdownExtractor(HTMLParser):
    def __init__(self, target_mode: str = "doc") -> None:
        super().__init__(convert_charrefs=True)
        self.target_mode = target_mode
        self.in_article = False
        self.depth = 0
        self.skip_depth = 0
        self.chunks: list[str] = []
        self.in_table = False
        self.table_rows: list[list[str]] = []
        self.table_caption: list[str] = []
        self.in_caption = False
        self.cur_row: list[str] | None = None
        self.cur_cell: list[str] | None = None
        self.list_stack: list[list] = []  # [tag, counter]
        self.link_stack: list[tuple[str, list[str]]] = []

    def _emit(self, text: str) -> None:
        if self.link_stack:
            self.link_stack[-1][1].append(text)
        elif self.in_caption:
            self.table_caption.append(text)
        elif self.in_table and self.cur_cell is not None:
            self.cur_cell.append(text)
        else:
            self.chunks.append(text)

    def handle_starttag(self, tag: str, attrs: list[tuple[str, str | None]]) -> None:
        tag = tag.lower()
        attr_map = {k.lower(): (v or "") for k, v in attrs}
        cls = attr_map.get("class", "")

        if not self.in_article:
            if self.target_mode == "doc" and tag == "article" and "doc-article" in cls:
                self.in_article = True
                self.depth = 1
            elif self.target_mode == "main" and (tag == "main" or (tag == "article" and "legal-shell" in cls)):
                self.in_article = True
                self.depth = 1
            return

        self.depth += 1
        if self.skip_depth > 0:
            self.skip_depth += 1
            return

        if tag in ("script", "style", "nav", "svg", "button") or any(
            k in cls for k in ("doc-edit-bar", "edit-bar", "doc-actions", "copy-btn")
        ):
            self.skip_depth = 1
            return

        if tag == "a":
            href = attr_map.get("href", "").strip()
            self.link_stack.append((href, []))
            return

        if tag == "table":
            self.in_table = True
            self.table_rows = []
            self.table_caption = []
            self.in_caption = False
            return
        if self.in_table:
            if tag == "caption":
                self.in_caption = True
            elif tag == "tr":
                self.cur_row = []
            elif tag in ("th", "td"):
                self.cur_cell = []
            elif tag == "code":
                self._emit("`")
            return

        if tag in ("h1", "h2", "h3", "h4", "h5", "h6"):
            self._emit("\n\n" + "#" * int(tag[1]) + " ")
        elif tag in ("ul", "ol"):
            self.list_stack.append([tag, 0])
        elif tag == "li":
            if self.list_stack and self.list_stack[-1][0] == "ol":
                self.list_stack[-1][1] += 1
                self._emit(f"\n{self.list_stack[-1][1]}. ")
            else:
                self._emit("\n- ")
        elif tag == "pre":
            self._emit("\n\n```text\n")
        elif tag == "code":
            self._emit("`")
        elif tag == "p":
            self._emit("\n\n")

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

        if tag == "a" and self.link_stack:
            href, buf = self.link_stack.pop()
            label = re.sub(r"\s+", " ", "".join(buf)).strip()
            if href and label and not href.startswith("#") and not href.startswith("javascript:"):
                self._emit(f"[{label}]({href})")
            elif label:
                self._emit(label)
            self.depth -= 1
            if self.depth <= 0:
                self.in_article = False
            return

        if self.in_table:
            if tag == "caption":
                self.in_caption = False
            elif tag == "code":
                self._emit("`")
            elif tag in ("th", "td") and self.cur_cell is not None and self.cur_row is not None:
                text = re.sub(r"\s+", " ", "".join(self.cur_cell)).strip().replace("|", "\\|")
                self.cur_row.append(text)
                self.cur_cell = None
            elif tag == "tr" and self.cur_row is not None:
                if any(self.cur_row):
                    self.table_rows.append(self.cur_row)
                self.cur_row = None
            elif tag == "table":
                self.in_table = False
                self.in_caption = False
                caption = re.sub(r"\s+", " ", "".join(self.table_caption)).strip()
                if self.table_rows:
                    col_count = max(len(r) for r in self.table_rows)
                    norm = [r + [""] * (col_count - len(r)) for r in self.table_rows]
                    lines = ["\n\n" + (f"{caption}\n\n" if caption else "") + "| " + " | ".join(norm[0]) + " |"]
                    lines.append("| " + " | ".join(["---"] * col_count) + " |")
                    for row in norm[1:]:
                        lines.append("| " + " | ".join(row) + " |")
                    self.chunks.append("\n".join(lines) + "\n\n")
                self.table_rows = []
                self.table_caption = []
            self.depth -= 1
            if self.depth <= 0:
                self.in_article = False
            return

        if tag == "pre":
            self._emit("\n```\n\n")
        elif tag == "code":
            self._emit("`")
        elif tag in ("ul", "ol"):
            if self.list_stack:
                self.list_stack.pop()
            self._emit("\n")
        elif tag in ("h1", "h2", "h3", "h4", "h5", "h6"):
            self._emit("\n")

        self.depth -= 1
        if self.depth <= 0:
            self.in_article = False

    def handle_data(self, data: str) -> None:
        if not self.in_article or self.skip_depth > 0:
            return
        if data.strip() in STRIP_CHROME:
            return
        self._emit(data)


def normalize_markdown(raw: str) -> str:
    out: list[str] = []
    in_fence = False
    prev_blank = True
    for line in raw.splitlines():
        if line.lstrip().startswith("```"):
            in_fence = not in_fence
            out.append(line.strip())
            prev_blank = False
            continue
        if in_fence:
            out.append(line)
            prev_blank = False
            continue
        stripped = line.strip()
        if not stripped:
            if not prev_blank:
                out.append("")
                prev_blank = True
            continue
        out.append(stripped)
        prev_blank = False
    return "\n".join(out).strip() + "\n"


def extract_markdown(html_path: Path, target_mode: str = "doc") -> str:
    parser = CleanArticleMarkdownExtractor(target_mode=target_mode)
    parser.feed(html_path.read_text(encoding="utf-8"))
    raw = "".join(parser.chunks)
    raw = re.sub(r"\n\s*[•·]\s*\n", "\n", raw)
    return normalize_markdown(raw)


def main() -> None:
    full_sections = ["# GeoSweep Full Documentation Corpus\n"]
    count = 0
    html_files = sorted(DOCS_DIR.glob("*.html"))
    if not html_files:
        raise SystemExit(f"ERROR: No docs HTML files found under {DOCS_DIR}")
    for html_file in html_files:
        md_text = extract_markdown(html_file, target_mode="doc")
        html_file.with_suffix(".md").write_text(md_text, encoding="utf-8")
        full_sections.append(f"\n---\nSource: https://geosweep.app/docs/{html_file.name}\n\n{md_text}")
        count += 1

    core_count = 0
    for name in CORE_TRUST_PAGES:
        page = SITE_DIR / name
        if page.exists():
            md_text = extract_markdown(page, target_mode="main")
            if md_text.strip():
                full_sections.append(f"\n---\nSource: https://geosweep.app/{name}\n\n{md_text}")
                core_count += 1

    (SITE_DIR / "llms-full.txt").write_text("\n".join(full_sections), encoding="utf-8")
    print(f"Generated clean llms-full.txt ({count} docs + {core_count} core pages) and {count} Markdown mirrors with GFM tables.")


if __name__ == "__main__":
    main()
