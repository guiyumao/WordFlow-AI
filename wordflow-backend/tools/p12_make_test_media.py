"""Generate clearly-labelled self-authored P12 test illustrations (no external/model calls)."""
from __future__ import annotations

import json
from pathlib import Path

from PIL import Image, ImageDraw, ImageFont

ROOT = Path(__file__).resolve().parents[2]
OUT = ROOT / "docs" / "acceptance" / "P12" / "test-media"


def font(size: int):
    for name in ("C:/Windows/Fonts/arial.ttf", "C:/Windows/Fonts/segoeui.ttf"):
        try:
            return ImageFont.truetype(name, size)
        except OSError:
            continue
    return ImageFont.load_default()


def frame(title: str, subtitle: str, bg: tuple[int, int, int], accent: tuple[int, int, int], kind: str) -> Image.Image:
    im = Image.new("RGB", (640, 480), bg)
    d = ImageDraw.Draw(im)
    d.rectangle((16, 16, 624, 464), outline=(255, 255, 255), width=3)
    d.rectangle((16, 16, 624, 78), fill=(20, 28, 40))
    d.text((30, 28), "TEST ASSET · 项目自有测试素材（非真实拍摄）", fill=(255, 220, 120), font=font(20))
    if kind == "loop":
        d.ellipse((160, 150, 480, 380), outline=accent, width=22)
        d.line((320, 380, 320, 420), fill=accent, width=14)
        d.rectangle((290, 420, 350, 452), fill=(200, 200, 200), outline=(40, 40, 40), width=2)
        d.text((470, 230), "USB", fill=accent, font=font(28))
    elif kind == "spool":
        d.rectangle((180, 130, 460, 400), fill=(210, 190, 150), outline=(70, 50, 30), width=4)
        d.rectangle((150, 110, 490, 150), fill=(150, 110, 70), outline=(70, 50, 30), width=3)
        d.rectangle((150, 380, 490, 420), fill=(150, 110, 70), outline=(70, 50, 30), width=3)
        for y in range(165, 375, 28):
            d.line((190, y, 450, y), fill=accent, width=10)
        d.text((500, 200), "wrap", fill=accent, font=font(24))
    else:
        d.rectangle((120, 140, 520, 360), fill=accent, outline=(255, 255, 255), width=4)
        d.rectangle((250, 200, 390, 300), fill=(255, 255, 255))
    d.text((30, 100), title, fill=(255, 255, 255), font=font(34))
    d.text((30, 438), subtitle, fill=(230, 235, 240), font=font(18))
    return im


def main() -> None:
    OUT.mkdir(parents=True, exist_ok=True)
    specs = [
        ("self-test-loop.png", "wind the USB cable into a loop", "语境 A：绕成圈并捆好的 USB 线", (24, 52, 92), (80, 170, 255), "loop"),
        ("self-test-spool.png", "wind the USB cable around the spool", "语境 B：把 USB 线绕到线轴上", (46, 42, 80), (255, 170, 70), "spool"),
        ("self-test-admin-v1.png", "P12 Admin 场景 · 版本 1", "管理端生命周期测试图 v1", (24, 78, 60), (120, 230, 170), "box"),
        ("self-test-admin-v2.png", "P12 Admin 场景 · 版本 2", "管理端生命周期测试图 v2", (88, 44, 24), (255, 150, 90), "box"),
    ]
    meta = []
    for name, title, subtitle, bg, accent, kind in specs:
        path = OUT / name
        frame(title, subtitle, bg, accent, kind).save(path, format="PNG")
        meta.append({"file": name, "title": title, "caption": subtitle, "origin": "self_authored_test",
                     "author": "WordFlow P12 QA Fixture", "license": "CC0-1.0",
                     "source": "local://p12/self-authored-test", "basis": "PIL 本机绘制，仅用于 P12 验收；画面已明确标注 TEST ASSET"})
    (OUT / "test-media-sources.json").write_text(json.dumps(meta, ensure_ascii=False, indent=2), encoding="utf-8")
    print(json.dumps({"generated": [m["file"] for m in meta]}, ensure_ascii=False))


if __name__ == "__main__":
    main()