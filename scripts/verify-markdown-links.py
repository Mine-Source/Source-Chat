#!/usr/bin/env python3
"""Validate repository-relative Markdown links without network access."""

from __future__ import annotations

import re
import sys
from pathlib import Path
from urllib.parse import unquote, urlsplit

ROOT = Path(__file__).resolve().parents[1]
LINK = re.compile(r"!?\[[^\]]*\]\((<[^>]+>|[^)\s]+)")
MARKDOWN_FILES = {ROOT / "README.md", *ROOT.glob("*.md"), *ROOT.joinpath("docs").rglob("*.md")}


def local_target(source: Path, raw: str) -> Path | None:
    value = raw.strip()
    if value.startswith("<") and value.endswith(">"):
        value = value[1:-1]
    parsed = urlsplit(value)
    if parsed.scheme or parsed.netloc or not parsed.path:
        return None
    path = unquote(parsed.path)
    target = ROOT / path.lstrip("/") if path.startswith("/") else source.parent / path
    return target.resolve()


def main() -> int:
    failures: list[str] = []
    files = sorted(path for path in MARKDOWN_FILES if path.is_file())
    for source in files:
        content = source.read_text(encoding="utf-8")
        for match in LINK.finditer(content):
            target = local_target(source, match.group(1))
            if target is not None and not target.exists():
                failures.append(f"{source.relative_to(ROOT)}: missing local link target {match.group(1)}")
    if failures:
        print("\n".join(failures), file=sys.stderr)
        print(f"Found {len(failures)} broken local Markdown link(s).", file=sys.stderr)
        return 1
    print(f"Validated local Markdown links in {len(files)} file(s).")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
