"""Build a labelled contact sheet of audited scene pictures for human review.

    python tools/scene_review_sheet.py --status REVIEW_REQUIRED --limit 48
    python tools/scene_review_sheet.py --status APPROVED --out .work/scene-build/sheet-approved.png

The sheet is the review surface: one cell per asset, the word and its Chinese meaning
printed under the picture, so a human can accept or refuse a cell and the verdict is
written back with ``scene_build.py review`` (never silently 'confirmed' by the machine).

A cell number alone is not an identifier, so each sheet also writes ``<out>.map.json``
mapping "3" -> index key, and that key is what an accept/reject list must quote.
"""
from __future__ import annotations

import argparse
import json
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT))

from PIL import Image, ImageDraw  # noqa: E402

from app.services.ai import scene_audit as audit  # noqa: E402
from app.services.ai import scene_image as scene  # noqa: E402

CELL = (220, 190)
COLS = 6
LEXICON = ROOT.parent / "app" / "src" / "main" / "assets" / "lexicon" / "words.jsonl"
CJK_FONT = ("C:/Windows/Fonts/msyh.ttc", "C:/Windows/Fonts/simsun.ttc")


def _font(size: int = 12):
    """The default PIL bitmap font has no CJK glyphs, so a gloss would render as boxes."""
    from PIL import ImageFont
    for path in CJK_FONT:
        try:
            return ImageFont.truetype(path, size)
        except OSError:
            continue
    return ImageFont.load_default()


def meanings() -> dict[str, str]:
    """word -> "pos 中文释义", so the reviewer judges the picture against the meaning."""
    book: dict[str, str] = {}
    if not LEXICON.exists():
        return book
    with LEXICON.open(encoding="utf-8") as handle:
        for line in handle:
            line = line.strip()
            if not line:
                continue
            try:
                word, _wid, _phonetic, senses = json.loads(line)
            except ValueError:
                continue
            if senses:
                parts = senses[0]
                book[word.lower()] = f"{parts[0]} {parts[1]}"[:26]
    return book


def build(status: str, out: Path, limit: int, cols: int = COLS,
          thumb: tuple[int, int] = CELL, offset: int = 0) -> Path:
    index = audit.AuditIndex(scene.index_path())
    meaning = meanings()
    rows = []
    for asset, entry in index.entries.items():
        if entry.get("status") != status:
            continue
        # Review-queue pictures live outside media_root; the same lookup as the accept
        # path is used, otherwise a sheet for REVIEW_REQUIRED renders an empty grid.
        path = scene.find_asset_file(asset, entry)
        if path is None:
            continue
        word = entry.get("word", "?")
        rows.append((word, asset, path, meaning.get(str(word).lower(), "")))
    rows.sort(key=lambda row: (row[0], row[1]))
    rows = rows[offset: offset + limit]
    if not rows:
        raise SystemExit(f"no {status} assets to render")

    height = thumb[1] * ((len(rows) + cols - 1) // cols)
    sheet = Image.new("RGB", (thumb[0] * cols, height), (250, 250, 248))
    draw = ImageDraw.Draw(sheet)
    small = _font(11)
    mapping: dict[str, dict] = {}
    for number, (word, asset, path, gloss) in enumerate(rows, start=1):
        col, row = (number - 1) % cols, (number - 1) // cols
        box = (col * thumb[0], row * thumb[1], (col + 1) * thumb[0], (row + 1) * thumb[1])
        try:
            with Image.open(path) as image:
                image = image.convert("RGB")
                image.thumbnail((thumb[0] - 6, thumb[1] - 34))
                sheet.paste(image, (box[0] + 3, box[1] + 3))
        except Exception:
            draw.rectangle(box, outline=(200, 0, 0))
        draw.rectangle((box[0], box[1] + thumb[1] - 30, box[2], box[3]), fill=(255, 255, 255))
        draw.text((box[0] + 3, box[1] + thumb[1] - 29), f"{number}.{word}", fill=(20, 20, 20),
                  font=small)
        if gloss:
            draw.text((box[0] + 3, box[1] + thumb[1] - 16), gloss, fill=(90, 90, 96),
                      font=small)
        mapping[str(number)] = {"asset": asset, "word": word, "title": entry.get("title"),
                                "reason": entry.get("reasons"), "gloss": gloss}
    out.parent.mkdir(parents=True, exist_ok=True)
    if out.suffix.lower() in {".jpg", ".jpeg"}:
        sheet.save(out, quality=80, optimize=True)
    else:
        sheet.save(out)
    (out.with_suffix(out.suffix + ".map.json")).write_text(
        json.dumps(mapping, ensure_ascii=False, indent=1), encoding="utf-8")
    print(json.dumps({"status": status, "cells": len(rows), "path": str(out)},
                     ensure_ascii=False))
    return out


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--status", default="APPROVED")
    parser.add_argument("--out", default="")
    parser.add_argument("--limit", type=int, default=120)
    parser.add_argument("--offset", type=int, default=0)
    parser.add_argument("--cols", type=int, default=COLS)
    parser.add_argument("--thumb", default="200x180")
    args = parser.parse_args()
    width, _, height = args.thumb.partition("x")
    out = Path(args.out) if args.out else \
        ROOT / ".work" / "scene-build" / f"sheet-{args.status.lower()}.jpg"
    build(args.status, out, args.limit, args.cols, (int(width), int(height)),
          offset=args.offset)


if __name__ == "__main__":
    main()

