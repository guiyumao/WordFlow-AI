"""Contact sheet of real cached pictures, labelled with the word and its source."""
from __future__ import annotations

import json
import sys
from pathlib import Path

from PIL import Image, ImageDraw, ImageFont

ROOT = Path(__file__).resolve().parents[1]
MEDIA = ROOT / "wordflow-backend/media/scene"
OUT = ROOT / "docs/development/v1.4/evidence/scene"

WORDS = ["dog", "criminal", "painful", "penny", "fragrance", "equator",
         "hardware", "victim", "enthusiastic", "printed", "fuel", "trade"]

CELL = (360, 270)
LABEL = 46
COLS, ROWS = 3, 4
FONT_PATH = "C:/Windows/Fonts/msyh.ttc"
font = ImageFont.truetype(FONT_PATH, 20)
small = ImageFont.truetype(FONT_PATH, 15)

sheet = Image.new("RGB", (CELL[0] * COLS, (CELL[1] + LABEL) * ROWS), "#101418")
draw = ImageDraw.Draw(sheet)

found = 0
for index, word in enumerate(WORDS):
    meta = None
    image_path = None
    for sidecar in MEDIA.glob("*.json"):
        try:
            data = json.loads(sidecar.read_text(encoding="utf-8"))
        except Exception:  # noqa: BLE001
            continue
        if data.get("word") != word:
            continue
        candidate = MEDIA / f"{data['key']}.{data.get('ext', 'jpg')}"
        if candidate.exists():
            meta, image_path = data, candidate
            break
    col, row = index % COLS, index // COLS
    x, y = col * CELL[0], row * (CELL[1] + LABEL)
    if meta is None:
        draw.text((x + 16, y + 12), f"{word}: 无缓存图", font=font, fill="#ff6b6b")
        continue
    image = Image.open(image_path).convert("RGB")
    # Fill-crop, the same way the card draws it.
    scale = max(CELL[0] / image.width, CELL[1] / image.height)
    image = image.resize((round(image.width * scale), round(image.height * scale)), Image.LANCZOS)
    left = (image.width - CELL[0]) // 2
    top = int((image.height - CELL[1]) * 0.3) if image.height > CELL[1] else 0
    sheet.paste(image.crop((left, top, left + CELL[0], top + CELL[1])), (x, y))
    source = meta.get("provider_name", "?")
    credit = "维基共享" if source in {"wikipedia", "wikimedia"} else (
        "Openverse" if source == "openverse" else "AI 生成")
    draw.text((x + 10, y + CELL[1] + 4), word, font=font, fill="#f2f6fa")
    draw.text((x + 10, y + CELL[1] + 26), f"{credit} · {meta.get('license', '')}", font=small,
              fill="#8fa3b8")
    found += 1

OUT.mkdir(parents=True, exist_ok=True)
target = OUT / "art_sheet.png"
sheet.save(target)
print(f"{found}/{len(WORDS)} cells filled -> {target} {sheet.size}")
