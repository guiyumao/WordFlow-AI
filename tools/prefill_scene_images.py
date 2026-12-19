r"""Prefetch scene illustrations for the whole wordbook.

Reads the bundled lexicon (`app/src/main/assets/lexicon/words.jsonl`), asks the
scene-image service for one picture per word and writes a summary. The service
caches on disk, so re-running skips finished words: stop it any time and start
again with the same command.

    cd wordflow-backend
    .\.venv\Scripts\python.exe -B ..\tools\prefill_scene_images.py --limit 200

Function words (articles, prepositions, conjunctions, pronouns, modals) have no
picturable meaning and are skipped; they keep the curated atlas instead.
"""
from __future__ import annotations

import argparse
import asyncio
import json
import random
import sys
import time
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
BACKEND = ROOT / "wordflow-backend"
sys.path.insert(0, str(BACKEND))

from app.services.ai.scene_image import (  # noqa: E402
    SceneImageRequest,
    cache_key,
    load_cached,
    provide,
)

LEXICON = ROOT / "app/src/main/assets/lexicon/words.jsonl"
SKIP_POS = ("art", "prep", "conj", "pron", "aux", "int", "num", "det", "modal", "abbr")


def load_words(path: Path, limit: int, offset: int, skip: bool, pos_filter: str, min_rank: int,
               shuffle: bool = False, stride: int = 1) -> list[dict]:
    words: list[dict] = []
    with path.open(encoding="utf-8") as handle:
        for line in handle:
            line = line.strip()
            if not line:
                continue
            word, word_id, phonetic, senses = json.loads(line)
            if not senses or word_id < min_rank:
                continue
            pos, meaning = senses[0][0], senses[0][1]
            if skip and any(pos.lower().startswith(prefix) for prefix in SKIP_POS):
                continue
            if pos_filter and not pos.lower().startswith(pos_filter):
                continue
            words.append({"word": word, "id": word_id, "pos": pos, "meaning_zh": meaning})
    # Sampling has to happen over the whole eligible range, not over the first page,
    # otherwise a 200-word probe would only ever describe the easiest 200 words.
    if stride > 1:
        words = words[::stride]
    if shuffle:
        random.Random(20261215).shuffle(words)
    return words[offset:offset + limit] if limit else words[offset:]


async def fetch(entry: dict, sem: asyncio.Semaphore, results: list[dict], tries: int = 1) -> None:
    request = SceneImageRequest(word=entry["word"], meaning_zh=entry["meaning_zh"][:60])
    async with sem:
        if load_cached(cache_key(request)):
            results.append({**entry, "status": "cached"})
            return
        started = time.time()
        last = ""
        for attempt in range(max(1, tries)):
            try:
                meta = await provide(request)
            except Exception as exc:  # noqa: BLE001 - the summary needs the reason
                last = f"{type(exc).__name__}: {str(exc)[:70]}"
                # Transient CDN/429 answers are worth one more go, a real "no picture" is not.
                if attempt + 1 < tries:
                    await asyncio.sleep(2.0 + 3.0 * attempt)
                continue
            results.append({**entry, "status": meta["provider"],
                            "provider_name": meta["provider_name"],
                            "sec": round(time.time() - started, 1), "file": meta["file"]})
            return
        results.append({**entry, "status": "failed", "error": last})


async def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--lexicon", type=Path, default=LEXICON)
    parser.add_argument("--limit", type=int, default=100)
    parser.add_argument("--offset", type=int, default=0)
    parser.add_argument("--workers", type=int, default=3)
    parser.add_argument("--pos-filter", default="n", help="首义项词性前缀，默认只做名词")
    parser.add_argument("--all-pos", action="store_true")
    parser.add_argument("--min-rank", type=int, default=800,
                        help="跳过编号小于该值的超高频词（多为虚词，画不出图）")
    parser.add_argument("--shuffle", action="store_true", help="抽样，便于人工评估质量")
    parser.add_argument("--stride", type=int, default=1, help="等距抽样，例如 20 表示每 20 个词取 1 个")
    parser.add_argument("--tries", type=int, default=1,
                        help="每个词最多尝试几次（网络抖动导致的重试）")
    parser.add_argument("--retry-failed", type=Path, default=None,
                        help="读取上一份 summary.json，只重跑其中 failed 的词")
    parser.add_argument("--out", type=Path, default=ROOT / ".work/scene-prefill/summary.json")
    args = parser.parse_args()

    if args.retry_failed:
        previous = json.loads(args.retry_failed.read_text(encoding="utf-8"))
        words = [item for item in previous.get("items", []) if item.get("status") == "failed"]
        print(f"retrying {len(words)} failed words from {args.retry_failed}")
    else:
        words = load_words(args.lexicon, args.limit, args.offset, skip=True,
                           pos_filter="" if args.all_pos else args.pos_filter,
                           min_rank=args.min_rank, shuffle=args.shuffle,
                           stride=max(1, args.stride))

    results: list[dict] = []
    sem = asyncio.Semaphore(max(1, args.workers))
    started = time.time()
    done = 0
    lock = asyncio.Lock()

    async def runner(entry: dict) -> None:
        nonlocal done
        await fetch(entry, sem, results, tries=max(1, args.tries))
        async with lock:
            done += 1
            if done % 10 == 0 or done == len(words):
                print(f"  {done}/{len(words)}  {time.time() - started:.0f}s", flush=True)

    await asyncio.gather(*(runner(entry) for entry in words))

    counts: dict[str, int] = {}
    for item in results:
        counts[item["status"]] = counts.get(item["status"], 0) + 1
    summary = {
        "generated_at": int(time.time()),
        "words": len(results),
        "counts": counts,
        "seconds": round(time.time() - started, 1),
        "items": sorted(results, key=lambda item: item["id"]),
    }
    args.out.parent.mkdir(parents=True, exist_ok=True)
    args.out.write_text(json.dumps(summary, ensure_ascii=False, indent=1), encoding="utf-8")
    print(f"done {counts} in {summary['seconds']}s -> {args.out}")
    return 0


if __name__ == "__main__":
    raise SystemExit(asyncio.run(main()))
