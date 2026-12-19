r"""Print a review list of cached pictures so bad matches can be spotted fast.

    cd wordflow-backend
    .\.venv\Scripts\python.exe -B ..\tools\review_scene_images.py --limit 60
    .\.venv\Scripts\python.exe -B ..\tools\review_scene_images.py --drop "penny, trade"

Each line shows the word, where the picture came from, the file title and the page it
was taken from. `--drop` deletes those cache entries so the next request searches again,
which is how a wrong match (a shop named like the word) gets replaced.
"""
from __future__ import annotations

import argparse
import json
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
MEDIA = ROOT / "wordflow-backend/media/scene"


def load_entries() -> list[dict]:
    entries: list[dict] = []
    for sidecar in MEDIA.glob("*.json"):
        try:
            meta = json.loads(sidecar.read_text(encoding="utf-8"))
        except (OSError, ValueError):
            continue
        image = MEDIA / f"{meta.get('key')}.{meta.get('ext', 'jpg')}"
        meta["_image"] = image
        entries.append(meta)
    entries.sort(key=lambda item: item.get("word", ""))
    return entries


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--limit", type=int, default=40)
    parser.add_argument("--offset", type=int, default=0)
    parser.add_argument("--drop", default="", help="逗号分隔的词，删除其缓存以便重新检索")
    args = parser.parse_args()

    entries = load_entries()
    if args.drop:
        targets = {word.strip().lower() for word in args.drop.split(",") if word.strip()}
        dropped = 0
        for meta in entries:
            if meta.get("word") in targets:
                meta["_image"].unlink(missing_ok=True)
                (MEDIA / f"{meta['key']}.json").unlink(missing_ok=True)
                dropped += 1
        print(f"dropped {dropped} cache entries for {sorted(targets)}")
        return 0

    for meta in entries[args.offset:args.offset + args.limit]:
        print(f"{meta.get('word', '?'):16s} {meta.get('provider_name', '?'):10s} "
              f"{meta.get('title', '')[:64]!r}")
        if meta.get("source_url"):
            print(f"{'':16s} {meta['source_url'][:96]}")
    print(f"\n{len(entries)} cached pictures in {MEDIA}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
