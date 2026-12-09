#!/usr/bin/env python3
"""Generate site/docs/*.md mirrors and site/llms-full.txt from HTML docs."""
from html.parser import HTMLParser
from pathlib import Path
import re

SITE_DIR = Path("site")
DOCS_DIR = SITE_DIR / "docs"


class ArticleExtractor(HTMLParser):
    def __init__(self):
        super().__init__()
        self.in_article = False
        self.depth = 0
        self.chunks = []

    def handle_starttag(self, tag, attrs):
        attr_map = dict(attrs)
        if tag == "article" and "doc-article" in attr_map.get("class", ""):
            self.in_article = True
            self.depth = 1
            return
        if self.in_article:
            self.depth += 1
            if tag in ("h1", "h2", "h3"):
                self.chunks.append("\n" + "#" * int(tag[1]) + " ")
            elif tag == "li":
                self.chunks.append("\n- ")
            elif tag == "pre":
                self.chunks.append("\n```text\n")

    def handle_endtag(self, tag):
        if self.in_article:
            if tag == "pre":
                self.chunks.append("\n```\n")
            elif tag in ("p", "h1", "h2", "h3", "ul", "ol", "table"):
                self.chunks.append("\n")
            self.depth -= 1
            if self.depth <= 0:
                self.in_article = False

    def handle_data(self, data):
        if self.in_article:
            self.chunks.append(data)


def main():
    full_sections = ["# GeoSweep Full Documentation Corpus\n"]
    for html_file in sorted(DOCS_DIR.glob("*.html")):
        parser = ArticleExtractor()
        parser.feed(html_file.read_text(encoding="utf-8"))
        md_text = re.sub(r"\n{3,}", "\n\n", "".join(parser.chunks)).strip() + "\n"
        md_path = html_file.with_suffix(".md")
        md_path.write_text(md_text, encoding="utf-8")
        full_sections.append(f"\n---\nSource: https://geosweep.app/docs/{html_file.name}\n\n{md_text}")
    (SITE_DIR / "llms-full.txt").write_text("\n".join(full_sections), encoding="utf-8")
    print(f"Generated llms-full.txt and {len(full_sections) - 1} Markdown mirrors.")


if __name__ == "__main__":
    main()
