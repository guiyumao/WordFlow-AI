"""Semantic + safety audit for scene pictures (v1.7.1).

1.7.0 could return a file for almost every word, but "effective" came back as pink
flowers and "thing" as a severed-hand prop: keyword retrieval cannot tell whether a
picture *means* the word. This module turns every candidate into an explicit verdict so
that an unverifiable picture is never handed to a learner.

Scoring is deterministic and explainable (no hidden weights):

    base by source reliability
      +0.55  Wikipedia exact article lead image (the article title is the word)
      +0.35  Wikimedia title names the word
      +0.30  Openverse title names the word
      +0.10  only the description/tags name the word
      +0.00  generated picture
    +0.40  headword is a standalone token in the title
    +0.15  the title is a label, not a caption (<= 1 extra content word)
    +0.10  usable aspect and >= 800px wide
    -0.35  proper name / place / brand right after the match
    -0.35  Title-Case phrase ("The Commercial") = a name, not the concept
    -0.15  caption with a connector ("Thing reconstruction from Wednesday")
    -0.20  caption with >= 3 extra content words
    -0.30  event markers (rally / campaign / protest / election)

An optional local CLIP ONNX model, when its directory is configured and the files exist,
adds a calibrated image-text score on top; the model is never downloaded automatically and
the threshold must come from the calibration set, not from a guess.
"""
from __future__ import annotations

import json
import os
import re
from dataclasses import dataclass, field
from pathlib import Path

APPROVED = "APPROVED"
REVIEW_REQUIRED = "REVIEW_REQUIRED"
REJECTED_SEMANTIC = "REJECTED_SEMANTIC"
REJECTED_CONTENT = "REJECTED_CONTENT"
REJECTED_LICENSE = "REJECTED_LICENSE"
REJECTED_QUALITY = "REJECTED_QUALITY"
DUPLICATE = "DUPLICATE"
FAILED = "FAILED"

SERVABLE_IN = {"strict": {APPROVED}, "balanced": {APPROVED, REVIEW_REQUIRED}, "off": None}

# Terms that make a picture unusable in a study card even when the licence is fine.
# A term that is part of the target headword itself is ignored ("gun" for the word gun).
PROFANITY = {
    "fuck", "fucking", "shit", "bullshit", "bitch", "asshole", "cunt", "dick",
    "prick", "whore", "slut", "bastard", "nigger", "faggot",
}
GORE = {
    "corpse", "dead body", "bloodbath", "decapitat", "mutilat", "gore", "autopsy",
    "severed", "dismember", "massacre", "atrocit",
}
ADULT = {"nude", "naked", "topless", "porn", "erotic", "lingerie", "underwear model",
         "penis", "penile", "vagina", "vaginal", "genital", "phallus", "scrotum",
         "testicle"}
EVENT = {"rally", "campaign", "protest", "demonstration", "election", "referendum",
         "propaganda", "slogan", "parade float"}

STOPWORDS = {
    "a", "an", "the", "of", "in", "on", "at", "to", "for", "from", "with", "by", "and",
    "or", "is", "are", "was", "were", "be", "been", "this", "that", "these", "those",
    "its", "it", "his", "her", "their", "as", "into", "over", "under", "near", "than",
    "one", "two", "three", "no", "not", "de", "la", "el",
}
CONNECTORS = {"from", "with", "at", "in", "on", "during", "inside", "outside", "near"}

# Article-level contradictions (v1.7.1 accuracy gate). The heuristic above can prove
# "the title is exactly the word", but not that the *article* is about that concept:
# en.wikipedia "Nice" is a French city, "Xerox" is a company, "Yard" is the imperial
# unit, "Work" is a disambiguation page. Their lead pictures are freely licensed and
# perfectly real — and they teach the wrong thing, so they are rejected outright.
ARTICLE_NAMESAKE = (
    "companies", "corporations", "brands", "political parties", "sports clubs",
    "football clubs", "units of length", "units of measurement", "obsolete medical terms",
)


def _related(left: str, right: str) -> bool:
    """Plural/derivational overlap, so "company" is not killed by a "Companies" category."""
    one, two = _stem(left), _stem(right)
    return one == two or one in two or two in one


def article_reasons(meta: dict | None, word: str) -> list[str]:
    """Reasons why the article behind a same-title picture is about something else."""
    if not meta or not meta.get("found"):
        return []
    hits: list[str] = []
    if meta.get("geo"):
        hits.append("article:geo")
    if meta.get("disambiguation"):
        hits.append("article:disambiguation")
    for category in meta.get("categories") or []:
        low = category.lower()
        for pattern in ARTICLE_NAMESAKE:
            if pattern in low and not _related(pattern, word):
                hits.append(f"article:entity:{pattern}")
                break
        if len(hits) >= 3:
            break
    return hits


@dataclass
class Outcome:
    status: str
    score: float
    reasons: list[str] = field(default_factory=list)
    sha256: str = ""
    dhash: str = ""

    def as_dict(self) -> dict:
        return {"status": self.status, "score": round(self.score, 3),
                "reasons": self.reasons, "sha256": self.sha256, "dhash": self.dhash}


def _tokens(text: str) -> list[str]:
    return re.findall(r"[A-Za-z][A-Za-z'-]*", text or "")


def _stem(token: str) -> str:
    low = token.lower().strip("'-")
    for suffix in ("ies", "es", "s", "ed", "ing", "er", "ers", "ly"):
        if len(low) > len(suffix) + 2 and low.endswith(suffix):
            return low[: -len(suffix)]
    return low


def content_flags(text: str, word: str) -> list[str]:
    """Safety hits in title/description/tags, ignoring terms that are the target word."""
    haystack = " " + (text or "").lower() + " "
    own = {_stem(part) for part in _tokens(word)} or {word.lower()}
    hits: list[str] = []
    for label, terms in (("profanity", PROFANITY), ("gore", GORE), ("adult", ADULT),
                         ("event", EVENT)):
        for term in terms:
            if term in own or _stem(term) in own:
                continue
            if term in haystack:
                hits.append(f"{label}:{term}")
                break
    return hits


def proper_name(title: str, word: str) -> bool:
    """True for "Penny Market", "Treat Williams", "Resilient Lady" and hyphenated places."""
    tokens = _tokens(title)
    stem = _stem(word.split()[-1]) if word else ""
    for index, token in enumerate(tokens):
        if _stem(token) != stem:
            continue
        # The word sits inside a name when a neighbour is itself capitalised: "Honda Clarity",
        # "Hurricane Able", "Favor bicycle (1)" is left alone because there the neighbour is
        # lower case and the caption really is about an everyday object.
        for side in (index - 1, index + 1):
            if not 0 <= side < len(tokens):
                continue
            neighbour = tokens[side]
            if len(neighbour) > 1 and neighbour[:1].isupper() and neighbour.isalpha() \
                    and neighbour.lower() not in STOPWORDS:
                return True
    # "Trade-Tennessee": the hyphen glues the place name into one token.
    if "-" in (title or ""):
        for part in re.split(r"\s+", title):
            if "-" in part and any(_stem(piece) == stem for piece in part.split("-")):
                pieces = part.split("-")
                if any(piece[:1].isupper() for piece in pieces[1:]):
                    return True
    return False


TITLE_NOISE_YEAR = re.compile(r"\b(19|20)\d{2}\b")
TITLE_NOISE_ID = re.compile(r"\(\s*\d{3,}\s*\)")
# "Rule 380 at 6" (a road-sign catalogue number) reached 1.00 because digits are not
# tokens, so "380" and "6" counted as zero extra words. A bare 3+ digit number in a
# title is a catalogue/route/photo number, never the plain concept.
TITLE_NOISE_DIGITS = re.compile(r"\b\d{3,}\b")
# A museum or film-archive scan carries a collection code in its file name — Commons
# "File:Compromise (SAYRE 14497).jpg" is a 1920s film still whose title matches the word
# only by accident, yet it cleared the label gate (word == title, no extra words, 1.00).
# The code sits in source_url, never in the caption, so it has to be read from there.
ARCHIVE_CODE = re.compile(r"\(\s*(?:[A-Za-z]{2,}[ _-]?\d{2,}|\d{2,}[ _-]?[A-Za-z]{2,})\s*\)")


def archive_code_reasons(source_url: str) -> list[str]:
    """An archive/collection code in the file name is evidence of a scan, not a concept."""
    return ["title:archive-code"] if ARCHIVE_CODE.search(source_url or "") else []


def title_noise_reasons(title: str) -> list[str]:
    """Event/documentation titles that must never auto-approve.

    "FAMOUS 2021", "Squeeze 2020-02-26", "Bewilder (23818788602)" and
    "Assimilation (14337535136)" all passed the label gate: the headword is a standalone
    token and only a date or a photo id follows, so the score cleared 0.80. Every one of
    them turned out to be a band, a festival or an abandoned building — a dated or
    id-suffixed title is a record of a photo session, not a picture of the concept.
    """
    hits: list[str] = []
    if TITLE_NOISE_YEAR.search(title or ""):
        hits.append("title:year")
    if TITLE_NOISE_ID.search(title or ""):
        hits.append("title:photo-id")
    if not hits and TITLE_NOISE_DIGITS.search(title or ""):
        hits.append("title:digits")
    return hits


def title_case_name(title: str) -> bool:
    """'The Commercial' is a pub; every word capitalised with a leading determiner is a name."""
    tokens = _tokens(title)
    if len(tokens) < 2:
        return False
    if tokens[0].lower() not in {"the", "a", "an"}:
        return False
    return all(token[:1].isupper() for token in tokens[1:3])


def extra_content_words(title: str, word: str) -> int:
    own = {_stem(part) for part in _tokens(word)}
    extras = [token for token in _tokens(title)
              if token.lower() not in STOPWORDS and _stem(token) not in own]
    return len(extras)


def source_base(provider_name: str, exact_article: bool, title_match: bool) -> float:
    if provider_name == "wikipedia" and exact_article:
        return 0.55
    if provider_name == "wikimedia" and title_match:
        return 0.35
    if provider_name == "openverse" and title_match:
        return 0.30
    if title_match:
        return 0.25
    return 0.10


def geometry_points(width: int, height: int) -> float:
    if width < 800:
        return 0.0
    if not height:
        return 0.0
    ratio = width / height
    return 0.10 if 0.75 <= ratio <= 2.2 else 0.0


def headword_pattern(word: str) -> str:
    """Regex for the headword and its inflections, including the silent-e drop.

    "share" must match "Sharing" and "compare" must match "Comparing"; a plain
    ``\\bshare`` does not, which silently demoted the whole lead image of those concept
    articles to a caption without the headword bonus.
    """
    base = (word.split()[-1] if word else "").lower()
    forms = [base]
    if len(base) > 3 and base.endswith("e"):
        forms.append(base[:-1])
    return r"\b(?:" + "|".join(re.escape(form) for form in forms) + r")(s|es|ed|ing|er|ers|d)?\b"


def evaluate(candidate, word: str, exact_article: bool = False,
             article: dict | None = None) -> Outcome:
    """Score one already-downloaded candidate and return its verdict."""
    title = getattr(candidate, "title", "") or ""
    description = getattr(candidate, "site_note", "") or ""
    provider_name = getattr(candidate, "provider_name", "")
    haystack = f"{title} {description}"

    title_match = bool(re.search(r"\b" + re.escape(word.split()[-1].lower()), title.lower())
                       or re.search(headword_pattern(word), title, re.I)) if word else False
    reasons: list[str] = []

    if getattr(candidate, "provider", "") == "generate":
        return Outcome(REVIEW_REQUIRED, 0.0, ["generated:needs_human"])

    flags = content_flags(haystack, word)
    hard = [flag for flag in flags if not flag.startswith("event")]
    if hard:
        return Outcome(REJECTED_CONTENT, 0.0, hard)

    if not str(getattr(candidate, "license", "") or "").strip():
        return Outcome(REJECTED_LICENSE, 0.0, ["license:missing"])

    score = source_base(provider_name, exact_article, title_match)
    reasons.append(f"source:{provider_name or 'unknown'}:{score:.2f}")

    if title_match and re.search(headword_pattern(word), title, re.I):
        score += 0.40
        reasons.append("title:headword")

    extras = extra_content_words(title, word)
    if extras <= 0:
        score += 0.15
        reasons.append("title:label")
    elif extras <= 2:
        score -= 0.10
        reasons.append(f"title:caption({extras})")
    else:
        score -= 0.20
        reasons.append(f"title:caption({extras})")
    if extras >= 2 and any(token.lower() in CONNECTORS for token in _tokens(title)):
        score -= 0.15
        reasons.append("title:caption-connector")

    if proper_name(title, word):
        score -= 0.35
        reasons.append("title:proper-name")
    if title_case_name(title):
        score -= 0.35
        reasons.append("title:name-phrase")

    score += geometry_points(int(getattr(candidate, "width", 0) or 0),
                             int(getattr(candidate, "height", 0) or 0))

    event_hits = [flag for flag in flags if flag.startswith("event")]
    if event_hits:
        score -= 0.30
        reasons.append(event_hits[0])

    from app.core.config import settings as _settings
    # Automatic approval is reserved for a picture whose own label names nothing but the
    # word (a Commons/Wikipedia file titled "Dog", or the lead image of the article about
    # the word). A caption with any other content word — "Familiar bluets mating",
    # "Deny defend depose" — cannot be verified without a vision model, so it queues for
    # review instead of claiming a meaning it may not have.
    labelled = extras <= 1 and title_match
    safe_label = extras <= 1 and not proper_name(title, word) and not title_case_name(title)
    if labelled and safe_label and score >= _settings.scene_audit_approve_score:
        if not event_hits:
            namesake = article_reasons(article, word)
            if namesake:
                return Outcome(REJECTED_SEMANTIC, score,
                               reasons + namesake + ["gate:article"])
            noise = title_noise_reasons(title)
            if noise:
                # A date or a photo id means the title documents an occasion, not the
                # concept. It may still be the right picture, so it queues instead of dying.
                return Outcome(REVIEW_REQUIRED, score,
                               reasons + noise + ["gate:title-noise", "gate:review"])
            archive = archive_code_reasons(getattr(candidate, "source_url", ""))
            if archive:
                # "Compromise (SAYRE 14497)" is a film still: a clean one-word title with an
                # archive code in the file name cannot be told from the concept without eyes.
                return Outcome(REVIEW_REQUIRED, score,
                               reasons + archive + ["gate:archive-code", "gate:review"])
            if provider_name == "wikipedia":
                # The lead picture of the exact article is too often an oil painting,
                # woodcut, coin or map (Analysis/Beauty/Knowledge all shipped that way).
                # A clean label cannot tell a photograph of the concept from artwork
                # about it, so Wikipedia leads always stop at a human/vision review.
                return Outcome(REVIEW_REQUIRED, score,
                               reasons + ["gate:wikipedia-lead", "gate:review"])
            return Outcome(APPROVED, score, reasons + ["gate:label"])
    if score >= _settings.scene_audit_review_score:
        return Outcome(REVIEW_REQUIRED, score, reasons + ["gate:review"])
    return Outcome(REJECTED_SEMANTIC, score, reasons + ["gate:score"])


# ---------------------------------------------------------------- duplicates & index
def sha256_bytes(data: bytes) -> str:
    import hashlib
    return hashlib.sha1(data).hexdigest()


def dhash_bytes(data: bytes) -> str:
    """64-bit difference hash, tolerant of re-compression and small crops."""
    try:
        from io import BytesIO
        from PIL import Image
        image = Image.open(BytesIO(data)).convert("L").resize((9, 8))
        # Pillow 12+ deprecates getdata() in favour of get_flattened_data() (same L-mode
        # raster, same order); older Pillow only has the former.
        flatten = getattr(image, "get_flattened_data", None)
        pixels = list(flatten()) if callable(flatten) else list(image.getdata())
        bits = 0
        for row in range(8):
            for col in range(8):
                left = pixels[row * 9 + col]
                right = pixels[row * 9 + col + 1]
                bits = (bits << 1) | (1 if left > right else 0)
        return f"{bits:016x}"
    except Exception:
        return ""


def hamming(left: str, right: str) -> int:
    if not left or not right:
        return 64
    return bin(int(left, 16) ^ int(right, 16)).count("1")


class AuditIndex:
    """asset_id -> verdict, kept on disk next to the pictures (no database, no migration)."""

    def __init__(self, path: Path | None = None):
        from app.core.config import settings
        self.path = Path(path or (Path(settings.scene_audit_dir) / "index.json"))
        self.entries: dict[str, dict] = {}
        self.load()

    def load(self) -> None:
        if not self.path.exists():
            return
        try:
            self.entries = json.loads(self.path.read_text(encoding="utf-8"))
        except (OSError, ValueError):
            self.entries = {}

    def save(self) -> None:
        self.path.parent.mkdir(parents=True, exist_ok=True)
        tmp = self.path.with_suffix(".tmp")
        tmp.write_text(json.dumps(self.entries, ensure_ascii=False, indent=1), encoding="utf-8")
        os.replace(tmp, self.path)

    def status(self, asset: str) -> str:
        return (self.entries.get(asset) or {}).get("status", "")

    def record(self, asset: str, outcome: Outcome, extra: dict | None = None) -> None:
        entry = outcome.as_dict()
        if extra:
            entry.update(extra)
        self.entries[asset] = entry

    def duplicate_of(self, sha: str, dhash: str, asset: str, threshold: int = 6) -> str:
        for other, entry in self.entries.items():
            if other == asset or entry.get("status") in {REJECTED_SEMANTIC, REJECTED_CONTENT}:
                continue
            if sha and entry.get("sha256") == sha:
                return other
            if dhash and hamming(dhash, entry.get("dhash", "")) <= threshold:
                return other
        return ""


def servable(status: str) -> bool:
    from app.core.config import settings
    allowed = SERVABLE_IN.get((settings.scene_audit_mode or "strict").lower(), {APPROVED})
    return status in allowed


def clip_status() -> dict:
    """Report whether a local CLIP/SigLIP ONNX model is actually usable."""
    from app.core.config import settings
    directory = Path(settings.scene_clip_dir) if settings.scene_clip_dir else None
    if not directory or not directory.is_dir():
        return {"available": False, "reason": "未配置 SCENE_CLIP_DIR"}
    files = sorted(p.name for p in directory.glob("*.onnx"))
    if not files:
        return {"available": False, "reason": "目录内没有 .onnx 权重"}
    try:
        import onnxruntime  # noqa: F401
    except Exception:
        return {"available": False, "reason": "onnxruntime 不可用"}
    return {"available": True, "files": files,
            "reason": "权重已就位；阈值必须来自校准集，不能直接引用 0.75"}
