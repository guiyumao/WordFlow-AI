"""Read-only access to the bundled ECDICT-derived lexicon (app/src/main/assets/lexicon).

The Android app already ships ``words.jsonl`` (8231 entries: [word, rank, ipa,
senses]) and ``links.jsonl`` ([pack, word, kind, weight]). P11 reuses this file as
the deterministic source for new-word candidates, meanings and confusable
options so the plan never invents vocabulary. If the asset is missing (e.g. a
backend-only checkout) the functions return empty results and callers degrade.
"""
from __future__ import annotations

import json
from functools import lru_cache
from pathlib import Path

_ASSET_DIR = Path(__file__).resolve().parents[4] / "app" / "src" / "main" / "assets" / "lexicon"

PACKS = ("CET4", "CET6", "KAOYAN_1", "KAOYAN_2", "DAILY", "IELTS")


@lru_cache(maxsize=1)
def _words() -> dict[str, dict]:
    result: dict[str, dict] = {}
    path = _ASSET_DIR / "words.jsonl"
    if not path.exists():
        return result
    with path.open("r", encoding="utf-8") as handle:
        for line in handle:
            line = line.strip()
            if not line:
                continue
            try:
                word, rank, ipa, senses = json.loads(line)
            except (ValueError, TypeError):
                continue
            meanings = []
            for sense in senses or []:
                if isinstance(sense, list) and len(sense) >= 2:
                    meanings.append({"pos": str(sense[0]), "meaning": str(sense[1])})
            if not meanings:
                continue
            result[str(word).lower()] = {
                "word": str(word),
                "rank": int(rank or 0),
                "ipa": str(ipa or ""),
                "senses": meanings,
                "meaning": f"{meanings[0]['pos']} {meanings[0]['meaning']}".strip(),
            }
    return result


@lru_cache(maxsize=1)
def _pack_words() -> dict[str, tuple[str, ...]]:
    tags: dict[str, set[str]] = {}
    path = _ASSET_DIR / "links.jsonl"
    if path.exists():
        with path.open("r", encoding="utf-8") as handle:
            for line in handle:
                line = line.strip()
                if not line:
                    continue
                try:
                    pack, word, _kind, _weight = json.loads(line)
                except (ValueError, TypeError):
                    continue
                if str(pack).upper() in PACKS:
                    tags.setdefault(str(pack).upper(), set()).add(str(word).lower())
    words = _words()
    ordered: dict[str, tuple[str, ...]] = {}
    for pack, members in tags.items():
        ordered[pack] = tuple(
            sorted((w for w in members if w in words), key=lambda w: (words[w]["rank"], w))
        )
    return ordered


def available() -> bool:
    return bool(_words())


def lookup(word: str) -> dict | None:
    return _words().get(str(word or "").strip().lower())


def pack_size(pack: str) -> int:
    return len(_pack_words().get(str(pack or "").upper(), ()))


def new_candidates(pack: str, exclude: set[str], limit: int = 50) -> list[dict]:
    """Deterministic new-word candidates for a book, rank-ordered, excluding known words."""
    words = _words()
    excluded = {str(w).strip().lower() for w in exclude if w}
    ordered = _pack_words().get(str(pack or "").upper(), ())
    result: list[dict] = []
    for word in ordered:
        if word in excluded:
            continue
        entry = words.get(word)
        if not entry:
            continue
        result.append({
            "word": entry["word"],
            "word_text": word,
            "rank": entry["rank"],
            "ipa": entry["ipa"],
            "meaning": entry["meaning"],
            "pack_id": str(pack or "").upper(),
        })
        if len(result) >= limit:
            break
    return result


def pack_words(pack: str) -> tuple[str, ...]:
    return _pack_words().get(str(pack or "").upper(), ())


def confusable_options(word: str, pack: str, count: int = 4) -> list[str]:
    """The word's own meaning plus deterministic distractor meanings from the same book."""
    words = _words()
    target = words.get(str(word or "").strip().lower())
    if not target:
        return []
    options = [target["meaning"]]
    pool = _pack_words().get(str(pack or "").upper(), ())
    if not pool:
        pool = tuple(sorted(words, key=lambda w: (words[w]["rank"], w)))
    start = target["rank"] % max(1, len(pool)) if pool else 0
    step = 1
    scanned = 0
    idx = start
    while len(options) < count and scanned < len(pool):
        candidate = words.get(pool[idx % len(pool)])
        idx += 7  # deterministic stride to avoid adjacent senses
        scanned += 1
        if not candidate or candidate["word"] == target["word"]:
            continue
        if candidate["meaning"] in options:
            continue
        options.append(candidate["meaning"])
        step += 1
    return options