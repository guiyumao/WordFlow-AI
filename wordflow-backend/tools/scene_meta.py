"""Article-level context for auto-approved pictures (v1.7.1 accuracy gate).

The 1.7.1 heuristic can tell "the title is exactly the word", but not whether the
*article* behind that title is about the concept or about a namesake: Wikipedia's
"Nice" is a French city, "Xerox" is a company, "Idiot" is a sculpture/novel. The lead
picture of such an article is real and freely licensed, yet it teaches the wrong thing.

This tool reads the article metadata that already exists on Wikipedia (coordinates,
categories, page type) plus the lead file's own description, and demotes any asset the
metadata contradicts. Nothing here guesses: every demotion carries the field that
triggered it, and the demotion is applied through the same audited withdrawal path as a
human review.
"""
from __future__ import annotations

import argparse
import asyncio
import json
import re
import sys
import time
from pathlib import Path
from urllib.parse import urlencode

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT))

import httpx  # noqa: E402

from app.services.ai import scene_audit as audit  # noqa: E402
from app.services.ai import scene_image as scene  # noqa: E402
from app.services.ai.scene_identity import normalize_word  # noqa: E402

WORK = ROOT / ".work" / "scene-build"
WIKI = "https://en.wikipedia.org/w/api.php"
COMMONS = "https://commons.wikimedia.org/w/api.php"


async def article_meta(client: httpx.AsyncClient, word: str) -> dict:
    params = urlencode({
        "action": "query", "format": "json", "maxlag": 5, "redirects": 1,
        "titles": word, "prop": "pageimages|pageprops|coordinates|categories",
        "piprop": "name", "cllimit": 40, "clshow": "!hidden",
    })
    resp = await client.get(f"{WIKI}?{params}", headers={"User-Agent": scene.USER_AGENT})
    resp.raise_for_status()
    pages = (resp.json().get("query") or {}).get("pages") or {}
    page = next(iter(pages.values()), None) or {}
    if not page or "missing" in page:
        return {"found": False}
    props = page.get("pageprops") or {}
    meta = {
        "found": True,
        "title": page.get("title", ""),
        "geo": bool(page.get("coordinates")),
        "disambiguation": props.get("disambiguation") is not None,
        "categories": [item.get("title", "").replace("Category:", "")
                       for item in page.get("categories") or []],
        "pageimage": page.get("pageimage") or "",
        "description": "",
        "file_categories": [],
    }
    if meta["pageimage"]:
        await asyncio.sleep(0.15)
        params = urlencode({
            "action": "query", "format": "json", "maxlag": 5,
            "titles": f"File:{meta['pageimage']}", "prop": "imageinfo",
            "iiprop": "extmetadata",
        })
        resp = await client.get(f"{COMMONS}?{params}", headers={"User-Agent": scene.USER_AGENT})
        resp.raise_for_status()
        files = (resp.json().get("query") or {}).get("pages") or {}
        info = (next(iter(files.values()), {}) or {}).get("imageinfo") or []
        ext = (info[0] or {}).get("extmetadata") or {} if info else {}
        text = (ext.get("ImageDescription") or {}).get("value") or ""
        meta["description"] = scene._strip_html(text)[:400]
        meta["file_categories"] = [piece.strip() for piece in
                                   ((ext.get("Categories") or {}).get("value") or "").split("|")
                                   if piece.strip()][:20]
    return meta


def _own_exempt(token: str, word: str) -> bool:
    """The target word may legitimately appear in its own picture metadata."""
    return token in word.lower() or word.lower() in token


def judge(word: str, meta: dict) -> list[str]:
    """Same rule set as the online gate (app.services.ai.scene_audit.article_reasons).

    Quality signals such as "the lead file is a 19th-century engraving" are deliberately
    NOT here: they lower a picture's usefulness, not its correctness, and demoting them
    would cost coverage without buying accuracy.
    """
    return audit.article_reasons(meta, word)



def approved_words() -> list[str]:
    book = scene.slot_book()
    words = []
    for key, slots in book.items():
        word = key.split("#s")[0]
        if slots:
            words.append(word)
    return sorted(set(words))


async def gather(words: list[str]) -> dict:
    out: dict[str, dict] = {}
    async with httpx.AsyncClient(timeout=scene.OUTBOUND_TIMEOUT) as client:
        for number, word in enumerate(words, start=1):
            try:
                meta = await article_meta(client, word.replace(" ", "_"))
            except Exception as error:  # noqa: BLE001 - one word must not stop the sweep
                meta = {"found": False, "error": f"{type(error).__name__}"}
            meta["demotions"] = judge(word, meta)
            out[word] = meta
            if number % 20 == 0:
                print(f"{number}/{len(words)}", flush=True)
            await asyncio.sleep(0.2)
    return out


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--apply", action="store_true",
                        help="write demotions.json for tools/scene_build.py review")
    parser.add_argument("--words", default="", help="comma separated subset")
    args = parser.parse_args()

    words = [normalize_word(part) for part in args.words.split(",") if part.strip()] \
        or approved_words()
    started = time.time()
    data = asyncio.run(gather(words))
    WORK.mkdir(parents=True, exist_ok=True)
    (WORK / "article-meta.json").write_text(
        json.dumps(data, ensure_ascii=False, indent=1), encoding="utf-8")

    demoted = {word: meta for word, meta in data.items() if meta.get("demotions")}
    summary = {
        "words": len(words),
        "demoted": len(demoted),
        "reasons": {word: meta["demotions"] for word, meta in demoted.items()},
        "seconds": round(time.time() - started, 1),
    }
    print(json.dumps({k: summary[k] for k in ("words", "demoted", "seconds")},
                     ensure_ascii=False))
    for word, meta in demoted.items():
        title = str(meta.get("title", ""))[:40]
        print(f"  {word:16s} {title:42s} {meta['demotions']} | {meta['description'][:70]}")
    if args.apply:
        payload = {"reviewer": "article-meta",
                   "rejects": [{"word": word, "reason": ",".join(meta["demotions"])}
                               for word, meta in demoted.items()]}
        path = WORK / "demotions.json"
        path.write_text(json.dumps(payload, ensure_ascii=False, indent=1), encoding="utf-8")
        print(f"demotions -> {path}")


if __name__ == "__main__":
    main()
