"""Stable identity for one scene asset (word + sense + variant + pipeline).

The 1.7.0 cache key hashed the *page text* (Chinese gloss, scene description), so the
prefetch job, the word card and the dictionary all produced different keys for the same
word and the record was fetched again for each surface. 1.7.1 keys on a semantic id:

    asset_id = sha1(f"{PIPELINE}|{word}|s{sense}|v{variant}")[:16]

`word` is the stable English headword (the lexicon keeps it unique) and `sense` is the
dictionary sense ordinal, so ``bank`` sense 0 and sense 1 are separate assets while the
Chinese gloss, spacing or scene wording no longer matter.
"""
from __future__ import annotations

import hashlib
import re

PIPELINE = "wf-1.7.1"
LEGACY_PIPELINE = "v2"


def normalize_word(word: str) -> str:
    return " ".join((word or "").strip().lower().split())


def interrogate(word: str, sense: int) -> str:
    """Human readable semantic key, also stored in the sidecar for debugging."""
    return f"{normalize_word(word)}#s{int(sense)}"


def asset_id(word: str, sense: int = 0, variant: int = 0, pipeline: str = PIPELINE) -> str:
    raw = f"{pipeline}|{normalize_word(word)}|s{int(sense)}|v{int(variant)}"
    return hashlib.sha1(raw.encode("utf-8")).hexdigest()[:16]


def legacy_key(word: str, meaning_zh: str, scene_zh: str, variant: int = 0) -> str:
    """The 1.7.0 formula, needed only to map old files onto new ids."""
    raw = "|".join([LEGACY_PIPELINE, normalize_word(word), (meaning_zh or "").strip(),
                    (scene_zh or "").strip()[:40], str(int(variant))])
    return hashlib.sha1(raw.encode("utf-8")).hexdigest()[:16]


def sense_from_sidecar(meta: dict) -> int:
    explicit = meta.get("sense")
    if isinstance(explicit, int) and explicit >= 0:
        return explicit
    return 0


def words_in(text: str) -> list[str]:
    return re.findall(r"[A-Za-z][A-Za-z'-]*", text or "")
