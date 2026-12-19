"""Scene illustrations for the picture-memory practice.

The rule for every word in the wordbook is "one picture, search before
generation":

1. Search a free-licensed media library (Wikimedia Commons is the primary
   source: sub-second API, complete license/author metadata; Openverse is the
   second source for photos Commons does not have).
2. Only when the search yields nothing usable, generate an illustration.

Every candidate is gated on width, aspect ratio, licence and title relevance,
then audited for meaning and safety before it may be served (v1.7.1). Results are
cached under a semantic asset id — word + sense + variant — so the prefetch job, the
word card and the dictionary all resolve the same file, and the Chinese gloss no
longer splits one word into several assets.
"""
from __future__ import annotations

import asyncio
import base64
import hashlib
import json
import os
import re
import time
from dataclasses import dataclass
from pathlib import Path
from urllib.parse import quote, unquote, urlencode, urlsplit

import httpx
from pydantic import BaseModel, Field, field_validator

from app.core.config import settings
from app.core.exceptions import AppBusinessError
from app.services.ai import scene_audit as audit
from app.services.ai.scene_identity import PIPELINE, asset_id

PIPELINE_VERSION = PIPELINE

# Words that carry no visual information: keeping them out of the search string
# is the difference between a picture of the word and a picture of the grammar.
STOPWORDS = {
    "the", "and", "but", "for", "with", "that", "this", "these", "those", "from",
    "have", "has", "had", "was", "were", "are", "is", "been", "being", "will",
    "would", "could", "should", "can", "may", "might", "must", "shall", "not",
    "you", "your", "yours", "they", "them", "their", "she", "her", "him", "his",
    "our", "ours", "its", "what", "when", "where", "which", "while", "who",
    "how", "why", "all", "any", "some", "more", "most", "very", "just", "about",
    "into", "onto", "over", "under", "again", "then", "than", "there", "here",
    "because", "before", "after", "also", "only", "even", "still", "such",
    "like", "get", "got", "gets", "one", "two", "out", "off", "own", "same",
    "way", "thing", "things", "something", "really", "much", "many", "now",
    "let", "make", "made", "makes", "take", "took", "give", "gave", "come",
    "came", "goes", "went", "said", "says", "say", "well", "back", "down",
}

ALLOWED_LICENSES = {"cc0", "pdm", "by", "by-sa"}

MIN_WIDTH = 560
MIN_HEIGHT = 420
MIN_ASPECT = 0.75
# The lead photo of a Wikipedia article is authored for the concept, not picked from a
# keyword search, so a portrait 2:3 frame (e.g. "Shadow", 2667x4000) is still the right
# picture. Only the lead path may use the looser ratio.
LEAD_MIN_ASPECT = 0.55
MAX_ASPECT = 2.6
MIN_BYTES = 8 * 1024
MAX_BYTES = 3 * 1024 * 1024
MAX_CANDIDATES = 6

OUTBOUND_TIMEOUT = httpx.Timeout(25.0, connect=10.0)
GENERATE_TIMEOUT = httpx.Timeout(80.0, connect=10.0)
# Wikimedia's upload servers reject library user agents ("python-httpx"…) with 403, which
# silently killed a third of the candidates. Identify the app, not the HTTP client.
USER_AGENT = ("WordFlowAI/1.7 (English vocabulary study app; "
              "contact: wordflow-backend@example.com)")

# Free Pollinations allows one image per 45s per network; the service answers
# 402/503 instead of queueing. Remember the refusal so a prefetch run does not
# spend a request per word on a source that is currently closed.
_generate_blocked_until = 0.0


class SceneImageRequest(BaseModel):
    word: str = Field(min_length=1, max_length=80)
    meaning_zh: str = Field(default="", max_length=120)
    scene_zh: str = Field(default="", max_length=120)
    sentence: str = Field(default="", max_length=300)
    variant: int = Field(default=0, ge=0, le=50)
    # Dictionary sense ordinal. ``bank`` #0 (银行) and #1 (河岸) are different pictures.
    sense: int = Field(default=0, ge=0, le=40)

    @field_validator("word")
    @classmethod
    def normalize(cls, text: str) -> str:
        clean = " ".join(text.lower().split())
        if not re.fullmatch(r"[a-z]+(?:[-' ][a-z]+)*", clean):
            raise ValueError("请输入英文单词或短语")
        return clean


@dataclass
class Candidate:
    provider: str          # "search" or "generate"
    provider_name: str     # wikimedia / openverse / pollinations / images-api
    url: str
    width: int
    height: int
    license: str
    author: str
    source_url: str
    title: str = ""
    site_note: str = ""     # description/tags text, used by the semantic audit
    fallback_url: str = ""  # original file, tried when the thumbnail endpoint refuses


def media_root() -> Path:
    root = Path(settings.scene_image_dir)
    if not root.is_absolute():
        root = Path(__file__).resolve().parents[3] / root
    root.mkdir(parents=True, exist_ok=True)
    return root


def cache_key(req: SceneImageRequest) -> str:
    """Semantic asset id: the same file for prefetch, card and dictionary."""
    return asset_id(req.word, req.sense, req.variant)


def audit_dir() -> Path:
    root = media_root() / "_audit"
    root.mkdir(parents=True, exist_ok=True)
    return root


def index_path() -> Path:
    return audit_dir() / "index.json"


def slot_path() -> Path:
    return audit_dir() / "slots.json"


class SourceError(Exception):
    """A download that failed in a way the caller can classify and report."""

    def __init__(self, code: str, detail: str = ""):
        super().__init__(f"{code}:{detail}")
        self.code = code
        self.detail = detail


def classify_status(status: int) -> str:
    if status == 402:
        return "payment_required"
    if status == 403:
        return "forbidden"
    if status == 404:
        return "missing"
    if status == 410:
        return "gone"
    if status == 424:
        return "thumb_miss"
    if status == 429:
        return "rate_limited"
    if status >= 500:
        return "server_error"
    return f"http_{status}"


def log_dir() -> Path:
    return audit_dir() / "logs"


def content_words(text: str, word: str) -> list[str]:
    seen: list[str] = []
    blocked = {part for part in re.split(r"[^a-z']+", word.lower()) if part}
    for token in re.findall(r"[A-Za-z][A-Za-z'-]{3,}", text or ""):
        low = token.lower()
        if low in STOPWORDS or low in blocked or low in seen:
            continue
        seen.append(low)
    return seen


def search_query(req: SceneImageRequest) -> str:
    """The word or phrase itself: stripping stopwords from "come up with" leaves "up"."""
    return req.word[:60]


def generation_prompt(req: SceneImageRequest) -> str:
    """English only: Chinese characters in a prompt tend to be painted as glyphs."""
    scene = re.sub(r"[^\x20-\x7e]", " ", (req.sentence or "")).strip()
    bits = ["flat editorial illustration, calm muted palette"]
    bits.append(f'the idea of "{req.word}"')
    if scene:
        bits.append(f"scene: {scene[:160]}")
    bits.append("clear single subject, soft light, no text, no letters, no watermark")
    return ", ".join(bits)


def _aspect_ok(width: int, height: int, lead: bool = False) -> bool:
    if width < MIN_WIDTH or height < MIN_HEIGHT:
        return False
    ratio = width / max(1, height)
    floor = LEAD_MIN_ASPECT if lead else MIN_ASPECT
    return floor <= ratio <= MAX_ASPECT


def _mentions(text: str, word: str) -> bool:
    """The picture must at least be labelled with the word (or its inflection)."""
    haystack = (text or "").lower()
    if not haystack:
        return False
    for token in [part for part in re.split(r"[\s-]+", word) if len(part) >= 3]:
        pattern = r"\b" + re.escape(token) + r"(s|es|ed|ing|er|ers|ly|'s)?\b"
        if re.search(pattern, haystack):
            return True
    return False


def _strip_html(text: str) -> str:
    return re.sub(r"<[^>]+>", "", text or "").strip()[:140]


def _brand_like(title: str, word: str) -> bool:
    """True for "Penny Market"/"Trade Winds" style titles: a capitalised word right after
    the match marks a shop, a ship or a place, and "penny" must not illustrate the
    supermarket chain of the same name."""
    tokens = re.findall(r"[A-Za-z][A-Za-z'-]*", title or "")
    lowered = [token.lower() for token in tokens]
    stem = word.lower().rstrip("s")
    for index, token in enumerate(lowered):
        if token.rstrip("s") != stem:
            continue
        if index + 1 < len(tokens) and tokens[index + 1][:1].isupper():
            return True
    return False


def _download_url(info: dict) -> str:
    """Thumbnail URL on the host that actually serves this client.

    Wikimedia answers 403 ("Please honor our robot policy") on upload.wikimedia.org for
    this client, while thumb.wikimedia.org serves the same /thumb/ paths. Old API
    payloads also point thumbnails at upload.wikimedia.org, so the host is rewritten.
    """
    url = str(info.get("thumburl") or info.get("url") or "")
    if url.startswith("https://upload.wikimedia.org/") and "/thumb/" in url:
        url = url.replace("https://upload.wikimedia.org/", "https://thumb.wikimedia.org/", 1)
    return url


def _unscaled_upload(info: dict) -> bool:
    """True when thumburl fell back to the original file (source narrower than asked)."""
    url = str(info.get("thumburl") or "")
    return url.startswith("https://upload.wikimedia.org/") and "/thumb/" not in url


async def _repair_unscaled_thumbs(client: httpx.AsyncClient, payload: dict) -> dict:
    """Re-request a renderable thumbnail for sources narrower than iiurlwidth.

    The Commons API returns the original unscaled file when the source is smaller than
    the requested width, and that original sits on upload.wikimedia.org (403 here). Asking
    again at 480px makes the API return a thumb.wikimedia.org rendition instead.
    """
    pages = ((payload.get("query") or {}).get("pages") or {}) if isinstance(payload, dict) else {}
    broken = [page for page in pages.values()
              if _unscaled_upload((page.get("imageinfo") or [None])[0] or {})]
    ids = [str(page.get("pageid")) for page in broken if page.get("pageid")]
    if not ids:
        return payload
    params = urlencode({
        "action": "query", "format": "json", "maxlag": 5,
        "pageids": "|".join(ids[:20]), "prop": "imageinfo",
        "iiprop": "url", "iiurlwidth": 480,
    })
    try:
        resp = await client.get(f"https://commons.wikimedia.org/w/api.php?{params}",
                                headers={"User-Agent": USER_AGENT})
        resp.raise_for_status()
        fixed = ((resp.json().get("query") or {}).get("pages") or {})
    except (httpx.HTTPError, ValueError):
        return payload
    by_id = {str(page.get("pageid")): page for page in fixed.values()}
    for page in broken:
        info = ((by_id.get(str(page.get("pageid"))) or {}).get("imageinfo") or [None])[0] or {}
        thumb = str(info.get("thumburl") or "")
        if thumb and not _unscaled_upload({"thumburl": thumb}):
            page["imageinfo"][0]["thumburl"] = thumb
    return payload


def candidates_from_wikimedia(payload: dict, word: str,
                             require_mention: bool = True,
                             lead: bool = False) -> list[Candidate]:
    pages = ((payload.get("query") or {}).get("pages") or {}) if isinstance(payload, dict) else {}
    found: list[Candidate] = []
    for page in pages.values():
        info = (page.get("imageinfo") or [None])[0]
        if not info:
            continue
        if str(info.get("mime") or "") not in {"image/jpeg", "image/png"}:
            continue
        width = int(info.get("width") or 0)
        height = int(info.get("height") or 0)
        if not _aspect_ok(width, height, lead=lead):
            continue
        meta = info.get("extmetadata") or {}
        license_name = _strip_html((meta.get("LicenseShortName") or {}).get("value", ""))
        if not re.search(r"(CC0|CC BY|Public domain)", license_name, re.I):
            continue
        if re.search(r"(fair use|non-free|no derivative)", license_name, re.I):
            continue
        title = _strip_html((meta.get("ObjectName") or {}).get("value", ""))
        description = _strip_html((meta.get("ImageDescription") or {}).get("value", ""))
        in_title = _mentions(title, word)
        if require_mention and not (in_title or _mentions(description, word)):
            continue
        url = _download_url(info)
        if not url:
            continue
        found.append(Candidate(
            provider="search",
            provider_name="wikimedia",
            url=url,
            width=width,
            height=height,
            license=license_name,
            author=_strip_html((meta.get("Artist") or {}).get("value", "")) or "未署名作者",
            source_url=info.get("descriptionurl") or url,
            title=(title or description)[:120],
        ))
    # Order: a common-noun title that names the word, then other title mentions, then
    # description-only matches (gallery shots), with brand/place names last.
    found.sort(key=lambda item: (_brand_like(item.title, word),
                                 0 if _mentions(item.title, word) else 1,
                                 -item.width))
    return found


def candidates_from_openverse(payload: dict, word: str) -> list[Candidate]:
    found: list[Candidate] = []
    for item in (payload.get("results") if isinstance(payload, dict) else None) or []:
        license_name = str(item.get("license") or "").lower()
        if license_name not in ALLOWED_LICENSES:
            continue
        width = int(item.get("width") or 0)
        height = int(item.get("height") or 0)
        if not _aspect_ok(width, height):
            continue
        title = str(item.get("title") or "")
        tags = " ".join(str(tag.get("name", "")) for tag in (item.get("tags") or [])
                        if isinstance(tag, dict))
        if not (_mentions(title, word) or _mentions(tags, word)):
            continue
        url = item.get("thumbnail") or item.get("url") or ""
        if not str(url).startswith("http"):
            continue
        original = str(item.get("url") or "")
        # The original file is the primary URL: Openverse's own thumbnail proxy answers
        # 403/424 on a cache miss, while the copy on Flickr or the museum's server stays up.
        primary = original if original.startswith("http") else str(url)
        found.append(Candidate(
            provider="search",
            provider_name="openverse",
            url=primary,
            width=width,
            height=height,
            license=license_name.upper(),
            author=str(item.get("creator") or "未署名作者")[:80],
            source_url=str(item.get("foreign_landing_url") or primary),
            title=title[:120],
            fallback_url=str(url) if str(url).startswith("http") and str(url) != primary else "",
        ))
    # A pool of twenty lets us drop shop/ship/place names and still keep enough pictures.
    found = [item for item in found if not _brand_like(item.title, word)] or found
    found.sort(key=lambda item: 0 if _mentions(item.title, word) else 1)
    return found


def looks_like_image(data: bytes) -> str | None:
    if data[:3] == b"\xff\xd8\xff":
        return "jpg"
    if data[:8] == b"\x89PNG\r\n\x1a\n":
        return "png"
    if data[:4] == b"RIFF" and data[8:12] == b"WEBP":
        return "webp"
    if data[:6] in {b"GIF87a", b"GIF89a"}:
        return "gif"
    return None


class _Locks:
    """One lock per cache key so two requests never fetch the same picture twice."""

    def __init__(self) -> None:
        self._locks: dict[str, asyncio.Lock] = {}

    def get(self, key: str) -> asyncio.Lock:
        lock = self._locks.get(key)
        if lock is None:
            lock = asyncio.Lock()
            self._locks[key] = lock
        return lock

    def drop(self, key: str) -> None:
        self._locks.pop(key, None)


_locks = _Locks()
_outbound = asyncio.Semaphore(3)


async def _wikimedia(word: str, mention: str | None = None) -> list[Candidate]:
    """Commons file search. ``word`` is the query; ``mention`` is the target headword a
    title/description must name (defaults to the query)."""
    target = mention or word
    params = urlencode({
        "action": "query",
        "format": "json",
        "maxlag": 5,
        "generator": "search",
        "gsrsearch": f"{word} filetype:bitmap",
        "gsrnamespace": 6,
        "gsrlimit": 12,
        "prop": "imageinfo",
        "iiprop": "url|size|mime|extmetadata",
        "iiurlwidth": 800,
    })
    async with httpx.AsyncClient(timeout=OUTBOUND_TIMEOUT) as client:
        resp = await client.get(f"https://commons.wikimedia.org/w/api.php?{params}",
                                headers={"User-Agent": USER_AGENT})
        resp.raise_for_status()
        payload = await _repair_unscaled_thumbs(client, resp.json())
        return candidates_from_wikimedia(payload, target)


def _same_headword(title: str, word: str) -> bool:
    clean = re.sub(r"\s*\([^)]*\)", "", (title or "").strip()).lower()
    if clean == word:
        return True
    forms = {word + suffix for suffix in ("s", "es", "d", "ed", "ing", "er", "ers")}
    if word.endswith("e"):
        # Silent-e verbs drop the e before -ing/-ed: share→Sharing, compare→Comparing.
        stem = word[:-1]
        forms |= {stem + suffix for suffix in ("ing", "ed", "er", "ers")}
    return clean in forms


def _concept_title(candidates: list[str], word: str) -> str | None:
    """The article that stands for the word's idea, e.g. painful→Pain, lonely→Loneliness.

    Adjectives and a few abstract nouns have no article of their own but their concept
    does, and a concept lead image beats no picture at all. The shared stem must be at
    least four letters and the first three must agree, which keeps "unit" away from
    "United States" while still letting "criminal" reach "Crime".
    """
    word = word.lower().strip()
    if len(word) < 4:
        return None
    for title in candidates:
        clean = re.sub(r"\s*\([^)]*\)", "", (title or "").strip()).lower()
        if not clean or clean == word or "(" in (title or ""):
            continue
        # "Resilient Lady" is a ship: a capitalised second word marks a name, not a concept.
        words = re.sub(r"\s*\([^)]*\)", "", (title or "").strip()).split()
        if len(words) > 1 and any(part[:1].isupper() for part in words[1:]):
            continue
        # Numbered titles ("Unit 731") and list pages are named entities, not the idea.
        if re.search(r"\d", clean) or clean.startswith(("list of", "timeline of")):
            continue
        if not re.fullmatch(r"[a-z][a-z '-]*", clean):
            continue
        if clean[:3] != word[:3]:
            continue
        shared = 0
        for left, right in zip(clean, word):
            if left != right:
                break
            shared += 1
        if shared >= min(4, len(word)):
            return title
    return None


async def _wikipedia_lead(title: str, word: str) -> list[Candidate]:
    """Lead picture of one named article as a candidate (still audited like any other)."""
    await asyncio.sleep(0.2)
    params = urlencode({
        "action": "query", "format": "json", "maxlag": 5,
        "redirects": 1, "titles": title,
        "prop": "pageimages|pageprops", "piprop": "name",
    })
    async with httpx.AsyncClient(timeout=OUTBOUND_TIMEOUT) as client:
        resp = await client.get(f"https://en.wikipedia.org/w/api.php?{params}",
                                headers={"User-Agent": USER_AGENT})
        resp.raise_for_status()
        pages = (resp.json().get("query") or {}).get("pages") or {}
    page = next(iter(pages.values()), None) or {}
    if not page or "missing" in page:
        return []
    if (page.get("pageprops") or {}).get("disambiguation") is not None:
        return []
    file_name = page.get("pageimage")
    if not file_name:
        return []
    candidate = await _commons_file(file_name, word)
    if candidate is None:
        return []
    candidate.provider_name = "wikipedia"
    candidate.title = page.get("title", "")
    return [candidate]


async def _wikipedia_concept(word: str) -> list[Candidate]:
    """Fallback: search the encyclopedia and use the lead image of a same-stem article."""
    params = urlencode({
        "action": "query", "format": "json", "maxlag": 5,
        "list": "search", "srsearch": word, "srlimit": 6, "srnamespace": 0,
    })
    async with httpx.AsyncClient(timeout=OUTBOUND_TIMEOUT) as client:
        resp = await client.get(f"https://en.wikipedia.org/w/api.php?{params}",
                                headers={"User-Agent": USER_AGENT})
        resp.raise_for_status()
        hits = (resp.json().get("query") or {}).get("search") or []
    title = _concept_title([hit.get("title", "") for hit in hits], word)
    if not title:
        return []
    return await _wikipedia_lead(title, word)


async def _wikipedia_article(title: str, word: str) -> list[Candidate]:
    """Lead of a hand-picked article from CONCEPT_ARTICLES."""
    return await _wikipedia_lead(title, word)


async def _commons_file(file_name: str, word: str) -> Candidate | None:
    """License + 800px thumb of one Commons file, rejected unless the licence is free."""
    params = urlencode({
        "action": "query", "format": "json", "maxlag": 5,
        "titles": f"File:{file_name}",
        "prop": "imageinfo",
        "iiprop": "url|size|mime|extmetadata",
        "iiurlwidth": 800,
    })
    async with httpx.AsyncClient(timeout=OUTBOUND_TIMEOUT) as client:
        resp = await client.get(f"https://commons.wikimedia.org/w/api.php?{params}",
                                headers={"User-Agent": USER_AGENT})
        resp.raise_for_status()
        payload = await _repair_unscaled_thumbs(client, resp.json())
        found = candidates_from_wikimedia(payload, word, require_mention=False,
                                          lead=True)
    return found[0] if found else None


async def _wikipedia(word: str) -> list[Candidate]:
    """The lead image of the exact English article for the word.

    This is the high-precision source: "dog" gives the dog article's photo,
    while an adjective only matches if the article title really is that word
    ("resilient" must not borrow the cruise ship called Resilient Lady).
    """
    params = urlencode({
        "action": "query", "format": "json", "maxlag": 5,
        "redirects": 1, "titles": word,
        "prop": "pageimages|pageprops",
        "piprop": "name",
    })
    async with httpx.AsyncClient(timeout=OUTBOUND_TIMEOUT) as client:
        resp = await client.get(f"https://en.wikipedia.org/w/api.php?{params}",
                                headers={"User-Agent": USER_AGENT})
        resp.raise_for_status()
        pages = (resp.json().get("query") or {}).get("pages") or {}
    page = next(iter(pages.values()), None) or {}
    if not page or "missing" in page:
        return []
    if (page.get("pageprops") or {}).get("disambiguation") is not None:
        return []
    if not _same_headword(page.get("title", ""), word):
        return []
    file_name = page.get("pageimage")
    if not file_name:
        return []
    candidate = await _commons_file(file_name, word)
    if candidate is None:
        return []
    candidate.provider_name = "wikipedia"
    candidate.title = page.get("title", "")
    return [candidate]


_article_cache: dict[str, dict] = {}


async def article_context(word: str) -> dict:
    """Coordinates / page type / categories of the exact article, or {} when unknown.

    One request per word, cached for the life of the process: the same-title lead
    picture is only trustworthy when the article is about the concept, and this is the
    cheapest evidence that it is not ("Nice" = a city, "Xerox" = a company).
    """
    key = word.strip().lower()
    if key in _article_cache:
        return _article_cache[key]
    params = urlencode({
        "action": "query", "format": "json", "maxlag": 5, "redirects": 1,
        "titles": word.replace(" ", "_"),
        "prop": "pageimages|pageprops|coordinates|categories",
        "piprop": "name", "cllimit": 30, "clshow": "!hidden",
    })
    await _pace("wikipedia")
    try:
        async with _outbound:
            async with httpx.AsyncClient(timeout=OUTBOUND_TIMEOUT) as client:
                resp = await client.get(f"https://en.wikipedia.org/w/api.php?{params}",
                                        headers={"User-Agent": USER_AGENT})
                resp.raise_for_status()
                payload = resp.json()
    except (httpx.HTTPError, ValueError):
        _article_cache[key] = {}
        return {}
    pages = (payload.get("query") or {}).get("pages") or {}
    page = next(iter(pages.values()), None) or {}
    if not page or "missing" in page:
        meta = {"found": False}
    else:
        props = page.get("pageprops") or {}
        meta = {
            "found": True,
            "title": page.get("title", ""),
            "geo": bool(page.get("coordinates")),
            "disambiguation": props.get("disambiguation") is not None,
            "categories": [item.get("title", "").replace("Category:", "")
                           for item in page.get("categories") or []],
        }
    _article_cache[key] = meta
    return meta


async def _openverse(word: str, mention: str | None = None) -> list[Candidate]:
    target = mention or word
    params = urlencode({
        "q": word,
        "page_size": 20,
        "license": ",".join(sorted(ALLOWED_LICENSES)),
        "size": "large",
        "mature": "false",
    })
    # Anonymous Openverse allows a small burst per minute; a 429 during a batch is a
    # "slow down", not "no results". One paced retry recovers those words.
    for attempt in range(2):
        async with httpx.AsyncClient(timeout=OUTBOUND_TIMEOUT) as client:
            resp = await client.get(f"https://api.openverse.org/v1/images/?{params}",
                                    headers={"User-Agent": USER_AGENT})
        if resp.status_code == 429 and attempt == 0:
            await asyncio.sleep(2.5)
            continue
        resp.raise_for_status()
        return candidates_from_openverse(resp.json(), target)
    return []


async def _fetch_bytes(url: str) -> bytes:
    """One retry for a transient CDN blip; an explicit refusal is respected, not bypassed."""
    last: SourceError | None = None
    for attempt in range(2):
        try:
            async with httpx.AsyncClient(timeout=OUTBOUND_TIMEOUT, follow_redirects=True) as client:
                resp = await client.get(url, headers={"User-Agent": USER_AGENT})
        except httpx.TimeoutException:
            last = SourceError("timeout", url)
            await asyncio.sleep(0.8 + attempt)
            continue
        except httpx.HTTPError as error:
            raise SourceError("network", f"{type(error).__name__}:{url}") from error
        if resp.status_code >= 400:
            code = classify_status(resp.status_code)
            if resp.status_code in {424, 429, 500, 502, 503, 504} and attempt == 0:
                last = SourceError(code, url)
                await asyncio.sleep(0.8 + attempt)
                continue
            raise SourceError(code, f"{url}（{resp.status_code}）")
        return resp.content
    raise last or SourceError("network", url)


def _commons_file_name(url: str) -> str:
    """'Dog.jpg' from either a Commons original path or a /thumb/ path."""
    path = unquote(urlsplit(url or "").path)
    if "/commons/" not in path:
        return ""
    parts = path.split("/commons/", 1)[1].split("/")
    if parts and parts[0] == "thumb" and len(parts) >= 4:
        return parts[3]
    if len(parts) >= 3:
        return parts[2]
    return ""


async def _commons_thumb_url(url: str) -> str:
    """A renderable thumb.wikimedia.org rendition for a file URL on the blocked upload host.

    Openverse hands out direct upload.wikimedia.org originals, which this client gets a
    403 for. Asking the Commons API for a 640px rendition returns a thumb.wikimedia.org
    URL that downloads normally.
    """
    if "upload.wikimedia.org" not in (url or ""):
        return ""
    name = _commons_file_name(url)
    if not name:
        return ""
    params = urlencode({
        "action": "query", "format": "json", "maxlag": 5,
        "titles": f"File:{name}", "prop": "imageinfo",
        "iiprop": "url", "iiurlwidth": 640,
    })
    try:
        async with httpx.AsyncClient(timeout=OUTBOUND_TIMEOUT) as client:
            resp = await client.get(f"https://commons.wikimedia.org/w/api.php?{params}",
                                    headers={"User-Agent": USER_AGENT})
            resp.raise_for_status()
            pages = (resp.json().get("query") or {}).get("pages") or {}
    except (httpx.HTTPError, ValueError):
        return ""
    info = (next(iter(pages.values()), {}).get("imageinfo") or [None])[0] or {}
    if not info.get("thumburl") or _unscaled_upload(info):
        return ""
    thumb = _download_url(info)
    return thumb if thumb and "upload.wikimedia.org" not in thumb else ""


async def _download(candidate: Candidate) -> tuple[bytes, str]:
    """Thumbnail first, original file second: Openverse's thumbnail proxy answers 424
    whenever its cache misses, while the original on Flickr/the museum still works."""
    data: bytes | None = None
    first: SourceError | None = None
    try:
        data = await _fetch_bytes(candidate.url)
    except SourceError as error:
        first = error
        if error.code == "forbidden":
            # Wikimedia's upload host refuses this client; the same file is reachable as
            # a thumbnail on thumb.wikimedia.org.
            thumb = await _commons_thumb_url(candidate.url)
            if thumb:
                try:
                    data = await _fetch_bytes(thumb)
                    first = None
                except SourceError as again:
                    first = again
        if data is None and candidate.fallback_url and error.code not in {"payment_required", "rate_limited"}:
            try:
                data = await _fetch_bytes(candidate.fallback_url)
                first = None
            except SourceError:
                raise first or SourceError("network", candidate.url)
    if data is None:
        raise first or SourceError("network", candidate.url)
    if len(data) < MIN_BYTES:
        raise SourceError("too_small", str(len(data)))
    if len(data) > MAX_BYTES:
        raise SourceError("too_large", str(len(data)))
    kind = looks_like_image(data)
    if kind is None:
        raise SourceError("not_image", candidate.url)
    return data, kind


def generation_available() -> bool:
    if not settings.scene_image_generate:
        return False
    if settings.scene_image_api_url and settings.scene_image_api_key:
        return True
    # The zero-config free generator is opt-in: its pictures carry a "pollinations.ai"
    # watermark and are abstract shapes for abstract words.
    if not settings.scene_image_generate_free:
        return False
    return time.time() >= _generate_blocked_until


async def _generate_via_api(req: SceneImageRequest, prompt: str) -> tuple[bytes, str]:
    """Any OpenAI-compatible /images/generations endpoint (SiliconFlow, DashScope…)."""
    width, _, height = settings.scene_image_size.partition("x")
    payload = {
        "model": settings.scene_image_model,
        "prompt": prompt,
        "n": 1,
        "size": f"{width}x{height or '600'}",
        "response_format": "b64_json",
    }
    url = settings.scene_image_api_url.rstrip("/") + "/images/generations"
    async with httpx.AsyncClient(timeout=GENERATE_TIMEOUT) as client:
        resp = await client.post(url, json=payload, headers={
            "Authorization": f"Bearer {settings.scene_image_api_key}",
            "Content-Type": "application/json",
        })
        resp.raise_for_status()
        body = resp.json()
    items = (body.get("data") or [{}]) if isinstance(body, dict) else [{}]
    first = items[0] if items else {}
    if first.get("b64_json"):
        data = base64.b64decode(first["b64_json"])
    elif first.get("url"):
        async with httpx.AsyncClient(timeout=OUTBOUND_TIMEOUT, follow_redirects=True) as client:
            resp = await client.get(first["url"], headers={"User-Agent": USER_AGENT})
            resp.raise_for_status()
            data = resp.content
    else:
        raise ValueError("图片接口没有返回图片")
    if len(data) < MIN_BYTES or len(data) > MAX_BYTES:
        raise ValueError("生成图片体积不合适")
    kind = looks_like_image(data)
    if kind is None:
        raise ValueError("生成结果不是图片")
    return data, kind


async def _generate_free(req: SceneImageRequest, prompt: str) -> tuple[bytes, str]:
    """Zero-config fallback. One image per 45s per network, so refusals are cached."""
    global _generate_blocked_until
    width, _, height = settings.scene_image_size.partition("x")
    seed = int(hashlib.sha1(f"{req.word}|{req.variant}".encode("utf-8")).hexdigest()[:6], 16) % 90000 + 1000
    query = urlencode({"width": width, "height": height or "600", "nologo": "true", "seed": seed})
    url = f"https://image.pollinations.ai/prompt/{quote(prompt)}?{query}"
    try:
        async with httpx.AsyncClient(timeout=GENERATE_TIMEOUT) as client:
            resp = await client.get(url, headers={"User-Agent": USER_AGENT})
    except httpx.HTTPError:
        raise
    if resp.status_code in {402, 429, 503}:
        _generate_blocked_until = time.time() + settings.scene_image_cooldown_sec
        raise AppBusinessError(50313, "生成通道已限流，稍后重试。", 503)
    resp.raise_for_status()
    data = resp.content
    if len(data) < MIN_BYTES or len(data) > MAX_BYTES:
        raise ValueError("生成图片体积不合适")
    kind = looks_like_image(data)
    if kind is None:
        raise ValueError("生成结果不是图片")
    return data, kind


def _meta_path(key: str) -> Path:
    return media_root() / f"{key}.json"


def attribution(meta: dict) -> str:
    if meta.get("provider") == "generate":
        return "AI 生成配图"
    return f"图片：{meta.get('author') or '未署名'}｜{meta.get('license') or 'CC'}"


def find_asset_file(asset: str, meta: dict | None = None) -> Path | None:
    """Locate a stored picture in the serving library, the review queue or quarantine.

    Three naming conventions have to be honoured, because 1.7.1 moved files between
    directories without renaming them:

    * served assets are ``<asset_id>.<ext>``;
    * pictures queued by a live request are ``<sha[:16]>.<ext>`` while the index key is
      ``r`` + ``sha[:15]``, so the key has to be matched by prefix;
    * pictures queued by the 1.7.0 migration kept their legacy digest name, which is
      recorded in the index entry as ``legacy_key`` — nothing else can find them.
    """
    names: list[str] = []
    legacy = str((meta or {}).get("legacy_key") or "")
    if legacy:
        names.append(legacy)
    names.append(asset)
    if asset[:1] in {"r", "x"}:
        names.append(asset[1:])
    for directory in (media_root(), review_dir(), media_root() / "_quarantine"):
        if not directory.exists():
            continue
        for name in names:
            if not name:
                continue
            for ext in ("jpg", "png", "webp", "jpeg"):
                granted = directory / f"{name}.{ext}"
                if granted.exists():
                    return granted
            hits = [path for path in sorted(directory.glob(f"{name}*"))
                    if path.suffix.lower() in {".jpg", ".jpeg", ".png", ".webp"}
                    and path.stem.startswith(name)]
            if hits:
                return hits[0]
    return None


def load_cached(key: str) -> dict | None:
    meta_file = _meta_path(key)
    if not meta_file.exists():
        return None
    try:
        meta = json.loads(meta_file.read_text(encoding="utf-8"))
    except (OSError, ValueError):
        return None
    image = media_root() / f"{key}.{meta.get('ext', 'jpg')}"
    if not image.exists():
        return None
    meta.update(file=str(image), key=key, cached=True, attribution=attribution(meta))
    return meta


class ProtectedAssetError(RuntimeError):
    """A write was aimed at a picture that must not be replaced silently.

    Two accidents have already cost real pictures: a generated fallback reused an
    ``asset_id`` that belonged to a just-promoted photo, and a stale whole-book slot
    write dropped the slot while the file stayed. Both were writes to an id that was
    already occupied. The default is now "refuse and report"; ``--force`` is the only
    way to replace an existing picture, and it is never implied by a batch run.
    """

    def __init__(self, asset: str, reason: str):
        super().__init__(f"{asset}: {reason}")
        self.asset = asset
        self.reason = reason


_PROTECTED_EXT = ("jpg", "jpeg", "png", "webp")


def existing_files(asset: str) -> list[Path]:
    """Every file an overwrite of ``asset`` would replace (picture + sidecar)."""
    found = [path for ext in _PROTECTED_EXT if (path := media_root() / f"{asset}.{ext}").exists()]
    meta = _meta_path(asset)
    if meta.exists():
        found.append(meta)
    return found


def protection_reason(asset: str) -> str | None:
    """Why ``asset`` may not be overwritten, or ``None`` when the id is free.

    ``approved`` is the hard case: the picture already passed the audit (or sits in an
    APPROVED slot) and is what learners see. ``existing`` covers everything else that
    still occupies the id, so a re-run can never clobber a queued picture either.
    """
    meta_file = _meta_path(asset)
    if meta_file.exists():
        try:
            status = json.loads(meta_file.read_text(encoding="utf-8")).get("audit_status")
        except (OSError, ValueError):
            status = None
        if status == audit.APPROVED:
            return "approved"
    for slots in slot_book().values():
        for item in slots if isinstance(slots, list) else []:
            if isinstance(item, dict) and item.get("asset") == asset \
                    and (item.get("status") or audit.APPROVED) == audit.APPROVED:
                return "approved"
    return "existing" if existing_files(asset) else None


def guard_overwrite(asset: str, force: bool = False) -> None:
    """Raise :class:`ProtectedAssetError` unless the caller explicitly forces it."""
    if force:
        return
    reason = protection_reason(asset)
    if reason:
        raise ProtectedAssetError(asset, reason)


def _save(key: str, word: str, data: bytes, ext: str, candidate: Candidate,
          prompt: str, query: str, sense: int = 0, outcome: audit.Outcome | None = None,
          slot: int = 0, force: bool = False) -> dict:
    # Nothing below may run for an occupied id without an explicit --force.
    guard_overwrite(key, force)
    root = media_root()
    image = root / f"{key}.{ext}"
    image.write_bytes(data)
    meta = {
        "key": key,
        "asset_id": key,
        "word": word,
        "sense": int(sense),
        "slot": int(slot),
        "ext": ext,
        "bytes": len(data),
        "provider": candidate.provider,
        "provider_name": candidate.provider_name,
        "license": candidate.license,
        "author": candidate.author,
        "source_url": candidate.source_url,
        "title": candidate.title,
        "width": candidate.width,
        "height": candidate.height,
        "query": query,
        "prompt": prompt if candidate.provider == "generate" else "",
        "created_at": int(time.time()),
        "pipeline": PIPELINE_VERSION,
        "audit_status": outcome.status if outcome else audit.APPROVED,
        "audit_score": round(outcome.score, 3) if outcome else None,
        "audit_reasons": outcome.reasons if outcome else [],
        "audit_source": "auto-heuristic-v1",
    }
    _meta_path(key).write_text(json.dumps(meta, ensure_ascii=False, indent=1), encoding="utf-8")
    meta.update(file=str(image), cached=False, attribution=attribution(meta))
    return meta


_last_call = {"wikipedia": 0.0, "wikimedia": 0.0, "openverse": 0.0}
# Per-source circuit breaker: one dead CDN must not cost 8000 words their turn.
_source_health: dict[str, dict] = {}


async def _pace(source: str) -> None:
    """Never hammer one Wikimedia endpoint; a prefetch job shares the same clock."""
    gap = {"wikipedia": 0.35, "wikimedia": 0.35, "openverse": 1.0}.get(source, 0.5)
    wait = _last_call.get(source, 0.0) + gap - time.time()
    if wait > 0:
        await asyncio.sleep(wait)
    _last_call[source] = time.time()


def source_open(name: str) -> bool:
    health = _source_health.get(name)
    if not health:
        return True
    return time.time() >= health.get("until", 0.0)


def _note_source(name: str, error: str | None) -> None:
    health = _source_health.setdefault(name, {"fails": 0, "until": 0.0, "errors": {}})
    if error is None:
        health["fails"] = 0
        health["until"] = 0.0
        return
    health["fails"] = int(health.get("fails", 0)) + 1
    health["errors"][error] = health["errors"].get(error, 0) + 1
    if error == "forbidden":
        # A 403 comes from one file path, not from the whole endpoint: Wikimedia answers it
        # for hot-linked uploads and for bursts. Cooling the source for two minutes over it
        # stalled 56 of 150 words in batch B3, so it only paces, it never shuts the source.
        return
    if health["fails"] >= 3:
        health["until"] = time.time() + 120
        health["fails"] = 0


def source_health() -> dict:
    return {name: {"fails": value.get("fails", 0), "errors": value.get("errors", {}),
                   "cooling": time.time() < value.get("until", 0.0)}
            for name, value in _source_health.items()}


_slots: dict[str, list[dict]] | None = None
_slots_stamp: float = -1.0


def slot_book() -> dict[str, list[dict]]:
    """asset slots per word#sense: the "换一张" list, rebuilt never re-downloaded.

    The file is re-read when its mtime changes, because a review batch or a prefetch run
    happens in another process: without this a long-lived uvicorn keeps serving the slot
    list it loaded at startup and newly approved pictures stay invisible until a restart.
    """
    global _slots, _slots_stamp
    try:
        stamp = slot_path().stat().st_mtime
    except OSError:
        stamp = -1.0
    if _slots is None or stamp != _slots_stamp:
        try:
            _slots = json.loads(slot_path().read_text(encoding="utf-8"))
        except (OSError, ValueError):
            _slots = {}
        repair_slots(_slots)
        _slots_stamp = stamp
    return _slots


def repair_slots(book: dict[str, list[dict]]) -> int:
    """Drop repeated assets: a duplicated slot is exactly how 换一张 replays one picture."""
    removed = 0
    for key, slots in list(book.items()):
        seen: set[str] = set()
        clean: list[dict] = []
        for item in slots if isinstance(slots, list) else []:
            asset = item.get("asset") if isinstance(item, dict) else None
            if not asset or asset in seen:
                removed += 1
                continue
            seen.add(asset)
            clean.append(item)
        book[key] = clean
    return removed


def persist_slots(key: str | None = None) -> None:
    """Write the slot list back, one word#sense at a time when a request changed it.

    A whole-book write from a long-lived process is how a review batch was lost: the
    server still held the book it loaded before the batch, so its save erased every slot
    the batch had just promoted. With ``key`` the file is re-read and only that entry is
    replaced; the batch tool, which owns every key, still writes the book as a whole.
    """
    path = slot_path()
    book = slot_book()
    if key is not None:
        try:
            disk = json.loads(path.read_text(encoding="utf-8"))
        except (OSError, ValueError):
            disk = {}
        if isinstance(disk, dict):
            disk[key] = list(book.get(key, []))
            book = disk
    tmp = path.with_suffix(".tmp")
    tmp.write_text(json.dumps(book, ensure_ascii=False, indent=1), encoding="utf-8")
    os.replace(tmp, path)
    global _slots_stamp
    try:
        _slots_stamp = path.stat().st_mtime
    except OSError:
        _slots_stamp = -1.0


def review_dir() -> Path:
    """Where rejected-but-interesting candidates land for human review (never served)."""
    root = audit_dir() / "review"
    root.mkdir(parents=True, exist_ok=True)
    return root


# Curated scene hints for abstract or polysemous Tier-1 words. A bare keyword search for
# "practice" returns motor-racing free practice sessions and "rule" returns road-sign
# catalogues; naming a concrete scene ("piano practice", "game rules") makes Commons and
# Openverse return photographs that actually show the concept. A hint only adds candidates
# — every candidate is still audited against the word itself before it may be served.
SEARCH_HINTS: dict[str, tuple[str, ...]] = {
    "practice": ("piano practice",),
    "rule": ("game rules",),
    "guide": ("mountain guide",),
    "compare": ("apples and oranges",),
    "subtle": ("subtle smile",),
    "test": ("exam test",),
    "resilient": ("resilient tree",),
    "flexible": ("gymnastics flexibility",),
    "address": ("postal address", "envelope address"),
    "solution": ("solution chemistry",),
    "supply": ("supply warehouse",),
    "protect": ("protecting",),
    "exploit": ("computer exploit",),
    "paradigm": ("paradigm",),
    "water": ("drinking water",),
    "income": ("cash income",),
    "share": ("people sharing",),
}


# Words whose own article is a disambiguation page (or whose concept lives under another
# title): the encyclopedia article whose lead picture actually shows the idea. Picked by
# hand from the disambiguation links; "Sharing" and "Ecological resilience" were confirmed
# to carry a usable lead, the rest are best-effort and still pass the normal audit.
CONCEPT_ARTICLES: dict[str, tuple[str, ...]] = {
    "share": ("Sharing",),
    "resilient": ("Ecological resilience",),
    "itinerary": ("Guidebook",),
    "ambiguous": ("Rabbit–duck illusion", "Ambiguity"),
    "water": ("Drinking water",),
    "protect": ("Personal protective equipment",),
    "copy": ("Photocopier",),
    "exploit": ("Exploit (computer security)",),
    "mitigate": ("Climate change mitigation",),
    "income": ("Wage",),
    "paradigm": ("Paradigm shift",),
    # The two remaining abstract Tier-1 gaps had no curated path at all, so Commons
    # returned only a linear-programming plot ("feasible") and a namesake event
    # ("compromise"). Both leads now queue for human review instead of being auto-served.
    "feasible": ("Feasibility study",),
    "compromise": ("Compromise",),
}


async def search(word: str) -> tuple[list[Candidate], list[str]]:
    """Wikipedia exact article → curated scene hints → Commons search → Openverse.

    Sources are collected until there are a few alternatives, not just one: a single
    CDN answer can be a 403 or a dead thumbnail, and stopping at the first non-empty
    source turned recoverable words ("criminal", "penny") into missing pictures.
    A candidate that already clears the automatic approval gate ends the search: there is
    nothing a later, weaker source could add.
    """
    notes: list[str] = []
    collected: list[Candidate] = []
    seen: set[str] = set()
    steps: list[tuple[str, tuple]] = []
    steps.append(("wikipedia", (word,)))
    for title in CONCEPT_ARTICLES.get(word.lower(), ()):
        steps.append(("article", (title, word)))
    for hint in SEARCH_HINTS.get(word.lower(), ())[:2]:
        steps.append(("wikimedia", (hint, word)))
        if settings.scene_image_openverse:
            steps.append(("openverse", (hint, word)))
    steps.append(("concept", (word,)))
    steps.append(("wikimedia", (word,)))
    steps.append(("openverse", (word,)))
    for kind, args in steps:
        name = "wikipedia" if kind in {"wikipedia", "concept", "article"} else kind
        if kind == "openverse" and not settings.scene_image_openverse:
            continue
        if any(audit.evaluate(item, word, _exact_article(item, word)).status == audit.APPROVED
               for item in collected):
            break
        if len(collected) >= MAX_CANDIDATES:
            break
        if not source_open(name):
            notes.append(f"{name}:cooling")
            continue
        await _pace(name)
        try:
            if kind == "wikipedia":
                found = await _wikipedia(*args)
            elif kind == "article":
                found = await _wikipedia_article(*args)
            elif kind == "concept":
                found = await _wikipedia_concept(*args)
            elif kind == "wikimedia":
                found = await _wikimedia(*args)
            else:
                found = await _openverse(*args)
        except (httpx.HTTPError, ValueError, KeyError) as exc:
            _note_source(name, type(exc).__name__)
            notes.append(f"{name}:{type(exc).__name__}")
            continue
        _note_source(name, None)
        if not found:
            notes.append(f"{name}:empty")
            continue
        for candidate in found:
            if candidate.url in seen:
                continue
            seen.add(candidate.url)
            collected.append(candidate)
    # A candidate that clears the automatic gate is tried before any caption-only match,
    # whatever order the sources answered in ("Sharing" lead before a share-taxi photo).
    ranked = sorted(collected, key=lambda item: 0 if audit.evaluate(
        item, word, _exact_article(item, word)).status == audit.APPROVED else 1)
    return ranked[:MAX_CANDIDATES], notes


def _exact_article(candidate: Candidate, word: str) -> bool:
    return candidate.provider_name == "wikipedia" and _same_headword(candidate.title, word)


def sense_tokens(req: SceneImageRequest) -> list[str]:
    """Content words of the example sentence, i.e. the context that picks a sense."""
    if req.sense <= 0:
        return []
    own = {part.lower() for part in req.word.split()}
    tokens = [token.lower() for token in re.findall(r"[A-Za-z][A-Za-z'-]*", req.sentence or "")]
    return [token for token in tokens if token not in STOPWORDS and token not in own]


def _sense_matches(candidate: Candidate, req: SceneImageRequest) -> bool:
    """A second sense may only reuse a picture that its own context actually mentions."""
    tokens = sense_tokens(req)
    if req.sense <= 0:
        return True
    if not tokens:
        return False
    haystack = f"{candidate.title} {candidate.site_note}".lower()
    return any(token in haystack for token in tokens)


def _free_slot(word: str, sense: int, start: int | None = None) -> tuple[int, str]:
    """First slot index that neither the slot file nor the sidecars already claim.

    ``len(book)`` is only correct for a book nobody else touched. A review batch running
    in another process plants slot 0 while the server still thinks the list is empty, and
    ``asset_id(word, sense, 0)`` then resolves to the *same* id — a generated fallback
    overwrote an approved picture and its sidecar exactly once. Asking the disk instead of
    the cached list keeps ids unique across processes.

    ``start`` lets a caller that appends (the review promote path) begin at the end of its
    own list while still skipping ids the disk already owns.
    """
    book = slot_book().get(f"{word}#s{sense}", [])
    taken = {item.get("asset") for item in book}
    slot = len(book) if start is None else max(int(start), 0)
    while True:
        asset = asset_id(word, sense, slot)
        if asset not in taken and not _meta_path(asset).exists() \
                and not any((media_root() / f"{asset}.{ext}").exists()
                            for ext in ("jpg", "png", "webp", "jpeg")):
            return slot, asset
        slot += 1


async def provide(req: SceneImageRequest) -> dict:
    """Return the picture for (word, sense, variant), or a classified refusal.

    1.7.1 rules: a candidate is served only after the audit returns a servable verdict,
    a slot never repeats an image, and `variant` past the end of the slot list is an
    explicit "no more pictures" instead of the same picture again.
    """
    book_key = f"{req.word}#s{req.sense}"
    book = slot_book().get(book_key, [])
    if req.variant < len(book):
        meta = load_cached(book[req.variant]["asset"])
        if meta and audit.servable(meta.get("audit_status", "")):
            return meta

    lock = _locks.get(book_key)
    async with lock:
        book = slot_book().get(book_key, [])
        if req.variant < len(book):
            meta = load_cached(book[req.variant]["asset"])
            if meta and audit.servable(meta.get("audit_status", "")):
                return meta
            book.pop(req.variant)
            slot_book()[book_key] = book

        query = search_query(req)
        prompt = generation_prompt(req)
        notes: list[str] = []
        index = audit.AuditIndex(index_path())
        used_sha = {item.get("sha") for item in book if item.get("sha")}
        used_hash = [item.get("dhash", "") for item in book if item.get("dhash")]

        pool: list[Candidate] = []
        if settings.scene_image_search:
            async with _outbound:
                pool, search_notes = await search(req.word)
            notes.extend(search_notes)
        if req.sense > 0 and not sense_tokens(req):
            # Without the sentence that carries the sense there is no evidence to pick a
            # picture; generating one would invent a meaning, so the word stays pictureless.
            notes.append("sense:no-context")

        for candidate in pool:
            if not _sense_matches(candidate, req):
                notes.append("sense:mismatch")
                continue
            try:
                async with _outbound:
                    data, ext = await _download(candidate)
            except SourceError as error:
                notes.append(f"download:{error.code}")
                _note_source(candidate.provider_name, error.code)
                continue
            exact = _exact_article(candidate, req.word)
            # The context of the *matched* article: a concept-fallback lead ("Sharing" for
            # "share") must not be judged by the disambiguation page at "Share".
            article = await article_context(candidate.title or req.word) if exact else None
            outcome = audit.evaluate(candidate, req.word, exact, article)
            sha = audit.sha256_bytes(data)
            dhash = audit.dhash_bytes(data)
            if sha in used_sha or any(audit.hamming(dhash, other) <= 6 for other in used_hash if other):
                notes.append("duplicate:candidate")
                index.record("x" + sha[:15], audit.Outcome(audit.DUPLICATE, 0.0,
                                                          ["duplicate:slot"], sha, dhash),
                             {"word": req.word, "sense": req.sense})
                continue

            if not audit.servable(outcome.status):
                notes.append(f"audit:{outcome.status}")
                index.record("r" + sha[:15], outcome,
                             {"word": req.word, "sense": req.sense,
                              "title": candidate.title, "source": candidate.provider_name,
                              "url": candidate.source_url})
                (review_dir() / f"{sha[:16]}.{ext}").write_bytes(data)
                continue

            slot, asset = _free_slot(req.word, req.sense)
            book = slot_book().get(book_key, [])
            if any(item.get("asset") == asset for item in book):
                notes.append("slot:collision")
                continue
            try:
                meta = _save(asset, req.word, data, ext, candidate, prompt, query,
                             sense=req.sense, outcome=outcome, slot=slot)
            except ProtectedAssetError as error:
                # The id is already owned by a real picture. Losing this candidate is
                # recoverable; replacing an approved picture is not.
                notes.append(f"protected:{error.reason}")
                continue
            book = list(book)
            book.append({"asset": asset, "sha": sha, "dhash": dhash,
                         "status": outcome.status, "title": candidate.title,
                         "provider": candidate.provider_name})
            slot_book()[book_key] = book
            persist_slots(book_key)
            index.record(asset, outcome, {"word": req.word, "sense": req.sense,
                                          "slot": slot, "title": candidate.title,
                                          "source": candidate.provider_name})
            index.save()
            if slot >= req.variant:
                _locks.drop(book_key)
                return meta

        # Generation is the fallback for a word's first picture only: 换一张 must come from
        # real candidates, otherwise the button would loop the paid/free generator forever.
        if req.sense == 0 and req.variant == 0 and generation_available():
            async with _outbound:
                try:
                    if settings.scene_image_api_url and settings.scene_image_api_key:
                        data, ext = await _generate_via_api(req, prompt)
                        name = "images-api"
                    elif settings.scene_image_generate_free:
                        data, ext = await _generate_free(req, prompt)
                        name = "pollinations"
                    else:
                        raise ValueError("生成通道未开启")
                except (httpx.HTTPError, ValueError, AppBusinessError) as exc:
                    notes.append(f"generate:{type(exc).__name__}")
                else:
                    candidate = Candidate(
                        provider="generate", provider_name=name, url="",
                        width=int(settings.scene_image_size.split("x")[0]),
                        height=int(settings.scene_image_size.split("x")[-1]) or 600,
                        license="AI 生成", author="WordFlow",
                        source_url="", title=req.word,
                    )
                    outcome = audit.evaluate(candidate, req.word)
                    slot, asset = _free_slot(req.word, req.sense)
                    try:
                        meta = _save(asset, req.word, data, ext, candidate, prompt, query,
                                     sense=req.sense, outcome=outcome, slot=slot)
                    except ProtectedAssetError as error:
                        # A generated picture may never take a real photo's id.
                        notes.append(f"protected:{error.reason}:generated")
                        meta = None
                    if meta is None:
                        _locks.drop(book_key)
                        index.save()
                        raise AppBusinessError(
                            40912, "配图槽位已被占用且受保护，已拒绝覆盖。", 409)
                    index.record(asset, outcome, {"word": req.word, "sense": req.sense,
                                                  "slot": slot, "source": name})
                    index.save()
                    if audit.servable(outcome.status):
                        fresh = list(slot_book().get(book_key, []))
                        fresh.append({"asset": asset, "sha": audit.sha256_bytes(data),
                                      "dhash": audit.dhash_bytes(data),
                                      "status": outcome.status, "title": req.word,
                                      "provider": name})
                        slot_book()[book_key] = fresh
                        persist_slots(book_key)
                        _locks.drop(book_key)
                        return meta
                    notes.append(f"audit:{outcome.status}:generated")

        _locks.drop(book_key)
        index.save()
        detail = "；".join(dict.fromkeys(notes[-5:])) if notes else ""
        suffix = f"（{detail}）" if detail else ""
        if req.variant > 0:
            raise AppBusinessError(
                40912, "没有更多合适的配图了。" + suffix, 409)
        if req.sense > 0:
            raise AppBusinessError(
                50312, "该义项暂无审核通过的配图，请先补充义项例句或描述。" + suffix, 503)
        raise AppBusinessError(
            50312, "暂时没有合适的配图，可先使用本地插画。" + suffix, 503)
