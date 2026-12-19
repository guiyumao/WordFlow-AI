"""V1.7.1 scene resource pipeline: manifest, audit, prefetch and the truth report.

Three jobs in one place, because they must share one identity and one verdict store:

    python tools/scene_build.py manifest   # 8231 words -> manifest.json
    python tools/scene_build.py audit      # re-audit the library, plant new asset ids
    python tools/scene_build.py audit --apply
    python tools/scene_build.py prefetch --limit 200 --offset 0
    python tools/scene_build.py report

Every number printed here is measurable: 词表覆盖率 (words with an approved picture),
义项覆盖率 (senses with an approved picture) and 成功率 all use different denominators
and are never mixed into one "98%".
"""
from __future__ import annotations

import argparse
import asyncio
import json
import shutil
import sys
import time
from collections import Counter, defaultdict
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT))

from app.core.config import settings  # noqa: E402
from app.services.ai import scene_audit as audit  # noqa: E402
from app.services.ai import scene_image as scene  # noqa: E402
from app.services.ai.scene_identity import asset_id, normalize_word  # noqa: E402

LEXICON = ROOT.parent / "app" / "src" / "main" / "assets" / "lexicon" / "words.jsonl"
WORK = ROOT / ".work" / "scene-build"


def meta_path(key: str) -> Path:
    return scene._meta_path(key)


def read_lexicon() -> list[dict]:
    rows: list[dict] = []
    with LEXICON.open(encoding="utf-8") as handle:
        for order, line in enumerate(handle, start=1):
            line = line.strip()
            if not line:
                continue
            word, word_id, phonetic, senses = json.loads(line)
            rows.append({
                "word": word,
                "word_id": int(word_id),
                "order": order,
                "phonetic": phonetic,
                "senses": [{"sense": index, "pos": item[0], "meaning_zh": item[1]}
                           for index, item in enumerate(senses)],
            })
    return rows


def sidecars() -> list[tuple[str, dict]]:
    found: list[tuple[str, dict]] = []
    for path in sorted(scene.media_root().glob("*.json")):
        try:
            meta = json.loads(path.read_text(encoding="utf-8"))
        except (OSError, ValueError):
            continue
        if "word" not in meta:
            continue
        found.append((path.stem, meta))
    return found


def image_of(key: str, meta: dict) -> Path:
    return scene.media_root() / f"{key}.{meta.get('ext', 'jpg')}"


# ---------------------------------------------------------------- scope rules
# Some words cannot honestly be illustrated: articles, prepositions, pronouns,
# conjunctions, auxiliaries and bare grammatical forms ("the", "of", "and", "be").
# Searching a picture for them returns the lead image of a same-named article or an
# AI picture of the letters themselves, which is exactly the semantic noise the
# acceptance report counted as a wrong picture. They are marked here and kept out
# of the prefetch queue and out of the coverage denominator.
CONTENT_POS = {"n.", "vt.", "vi.", "v.", "adj.", "adv.", "num.", "pl.", "vt.vi.", "vi.vt."}
FUNCTION_POS = {"art.", "prep.", "pron.", "conj.", "aux.", "abbr.", "pref.", "pl.", "int.", ""}
FUNCTION_WORDS = {
    "a", "an", "the", "be", "am", "is", "are", "was", "were", "been", "being",
    "have", "has", "had", "do", "does", "did", "done", "not", "no", "nor",
    "will", "would", "shall", "should", "can", "could", "may", "might", "must",
    "of", "in", "on", "at", "to", "for", "with", "by", "from", "as", "into",
    "about", "than", "then", "that", "this", "these", "those", "it", "its",
    "he", "she", "they", "them", "his", "her", "their", "we", "us", "you", "i",
    "me", "my", "our", "your", "who", "whom", "whose", "which", "what", "when",
    "where", "why", "how", "and", "or", "but", "if", "so", "because", "although",
    "though", "while", "there", "here", "one", "ones",
}


def scope_of(row: dict) -> str:
    """'content' when at least one sense can carry a picture, else 'function'."""
    word = row["word"].strip().lower()
    if word in FUNCTION_WORDS:
        return "function"
    for sense in row["senses"]:
        pos = (sense.get("pos") or "").strip()
        if pos in CONTENT_POS and pos not in {"pl."}:
            return "content"
    return "function"



# ------------------------------------------------------------------ manifest
def build_manifest() -> dict:
    rows = read_lexicon()
    index = audit.AuditIndex(scene.index_path())
    by_word_assets: dict[str, list[dict]] = defaultdict(list)
    for asset, entry in index.entries.items():
        if entry.get("word"):
            by_word_assets[entry["word"]].append({"asset": asset, **entry})
    book = scene.slot_book()

    words = []
    approved_words = 0
    sense_total = 0
    sense_approved = 0
    content_words = 0
    content_senses = 0
    content_approved_words = 0
    content_approved_senses = 0
    for row in rows:
        key = row["word"]
        scope = scope_of(row)
        assets = by_word_assets.get(key, [])
        approved = [item for item in assets if item.get("status") == audit.APPROVED]
        rejected = [item for item in assets if str(item.get("status", "")).startswith("REJECTED")]
        review = [item for item in assets if item.get("status") == audit.REVIEW_REQUIRED]
        senses = []
        for sense in row["senses"]:
            slots = len(book.get(f"{key}#s{sense['sense']}", []))
            senses.append({**sense, "asset_slots": slots,
                           "status": "配图已审核" if slots else "待建设"})
            sense_total += 1
            if slots:
                sense_approved += 1
            if scope == "content":
                content_senses += 1
                if slots:
                    content_approved_senses += 1
        if approved:
            approved_words += 1
        if scope == "content":
            content_words += 1
            if approved:
                content_approved_words += 1
        words.append({
            "word": key, "word_id": row["word_id"], "order": row["order"],
            "phonetic": row["phonetic"], "scope": scope,
            "senses": senses,
            "status": ("配图已审核" if approved else
                       "待复核" if review else
                       "已拒绝" if rejected else
                       "无需配图（虚词）" if scope == "function" else "待建设"),
            "assets": {"approved": len(approved), "review": len(review),
                       "rejected": len(rejected)},
        })

    manifest = {
        "pipeline": scene.PIPELINE_VERSION,
        "generated_at": int(time.time()),
        "lexicon": str(LEXICON.name),
        "audit_mode": settings.scene_audit_mode,
        "thresholds": {"approve": settings.scene_audit_approve_score,
                       "review": settings.scene_audit_review_score},
        "totals": {
            "words": len(rows),
            "senses": sense_total,
            "words_illustratable": content_words,
            "senses_illustratable": content_senses,
            "words_function_only": len(rows) - content_words,
            "words_with_approved_picture": approved_words,
            "senses_with_approved_picture": sense_approved,
            "word_coverage": round(approved_words / max(1, len(rows)), 4),
            "sense_coverage": round(sense_approved / max(1, sense_total), 4),
            "word_coverage_illustratable": round(content_approved_words / max(1, content_words), 4),
            "sense_coverage_illustratable": round(content_approved_senses / max(1, content_senses), 4),
        },
        "words_detail": words,
    }
    WORK.mkdir(parents=True, exist_ok=True)
    (WORK / "manifest.json").write_text(json.dumps(manifest, ensure_ascii=False, indent=1),
                                        encoding="utf-8")
    print(json.dumps(manifest["totals"], ensure_ascii=False))
    print(f"manifest -> {WORK / 'manifest.json'}  ({len(words)} rows)")
    return manifest


# ------------------------------------------------------------------ audit
def run_audit(apply: bool) -> dict:
    scene._slots = None
    index = audit.AuditIndex(scene.index_path())
    book: dict[str, list[dict]] = {}
    quarantine = scene.media_root() / "_quarantine"
    review_dir = scene.media_root() / "_audit" / "review"
    quarantine.mkdir(parents=True, exist_ok=True)
    review_dir.mkdir(parents=True, exist_ok=True)

    items = sidecars()
    # Legacy files share one word but not one slot: order them by creation time so the
    # first approved picture becomes slot 0 and "换一张" keeps a stable list.
    groups: dict[str, list[tuple[str, dict]]] = defaultdict(list)
    for key, meta in items:
        word = normalize_word(meta["word"])
        sense = 0
        groups[f"{word}#s{sense}"].append((key, meta))
    for group in groups.values():
        group.sort(key=lambda pair: pair[1].get("created_at", 0))

    seen_sha: dict[str, str] = {}
    counts = Counter()
    rows: list[dict] = []
    plan_moves: list[tuple[Path, Path]] = []

    for group_key, group in groups.items():
        word, _, sense_text = group_key.partition("#s")
        sense = int(sense_text)
        slots: list[dict] = []
        for key, meta in group:
            path = image_of(key, meta)
            if not path.exists():
                counts["missing_file"] += 1
                continue
            data = path.read_bytes()
            sha = audit.sha256_bytes(data)
            dhash = audit.dhash_bytes(data)
            candidate = scene.Candidate(
                provider=meta.get("provider", "search"),
                provider_name=meta.get("provider_name", ""),
                url=meta.get("source_url", ""),
                width=int(meta.get("width") or 0), height=int(meta.get("height") or 0),
                license=meta.get("license", ""), author=meta.get("author", ""),
                source_url=meta.get("source_url", ""), title=meta.get("title", ""),
            )
            outcome = audit.evaluate(candidate, word)
            record = {"word": word, "sense": sense, "legacy_key": key,
                      "title": meta.get("title"), "source": meta.get("provider_name"),
                      "provider": meta.get("provider")}
            if sha in seen_sha:
                outcome = audit.Outcome(audit.DUPLICATE, 0.0,
                                        [f"duplicate:{seen_sha[sha][:8]}"], sha, dhash)
            if outcome.status == audit.APPROVED:
                slot = len(slots)
                asset = asset_id(word, sense, slot)
                if apply:
                    target = scene.media_root() / f"{asset}.{meta.get('ext', 'jpg')}"
                    if path.resolve() != target.resolve():
                        shutil.copy2(path, target)
                    new_meta = dict(meta)
                    new_meta.update({
                        "key": asset, "asset_id": asset, "slot": slot, "sense": sense,
                        "pipeline": scene.PIPELINE_VERSION,
                        "audit_status": outcome.status, "audit_score": round(outcome.score, 3),
                        "audit_reasons": outcome.reasons + ["audit:migrated-from-1.7.0"],
                        "audit_source": "auto-heuristic-v1",
                        "legacy_key": key,
                    })
                    meta_path(asset).write_text(
                        json.dumps(new_meta, ensure_ascii=False, indent=1), encoding="utf-8")
                slots.append({"asset": asset, "sha": sha, "dhash": dhash,
                              "status": outcome.status, "title": meta.get("title"),
                              "provider": meta.get("provider_name")})
                seen_sha[sha] = asset
                counts["approved"] += 1
            else:
                counts[outcome.status] += 1
                if outcome.status in {audit.REJECTED_CONTENT, audit.REJECTED_SEMANTIC,
                                      audit.REJECTED_LICENSE, audit.REJECTED_QUALITY,
                                      audit.DUPLICATE}:
                    plan_moves.append((path, quarantine / path.name))
                    if path.with_suffix(".json").exists():
                        plan_moves.append((path.with_suffix(".json"),
                                           quarantine / path.with_suffix(".json").name))
                else:
                    plan_moves.append((path, review_dir / path.name))
                    plan_moves.append((path.with_suffix(".json"),
                                       review_dir / path.with_suffix(".json").name))
            record_id = (asset_id(word, sense, len(slots) - 1)
                         if outcome.status == audit.APPROVED else "r" + sha[:15])
            index.record(record_id, outcome, record)
            rows.append({"key": key, "word": word, "sense": sense,
                         "status": outcome.status, "score": round(outcome.score, 3),
                         "reasons": outcome.reasons, "title": meta.get("title"),
                         "provider_name": meta.get("provider_name"),
                         "url": meta.get("source_url")})
        if slots:
            book[group_key] = slots

    if apply:
        for source, target in plan_moves:
            if source.exists():
                shutil.move(str(source), str(target))
        scene._slots = book
        scene.persist_slots()
        index.save()

    report = {
        "applied": apply,
        "pipeline": scene.PIPELINE_VERSION,
        "audit_mode": settings.scene_audit_mode,
        "files": len(items),
        "words": len(groups),
        "approved": counts["approved"],
        "review": counts[audit.REVIEW_REQUIRED],
        "rejected": sum(value for key, value in counts.items()
                        if str(key).startswith("REJECTED")),
        "duplicate": counts[audit.DUPLICATE],
        "missing_file": counts["missing_file"],
        "by_status": dict(counts),
        "rejects": [row for row in rows if row["status"] != audit.APPROVED][:40],
        "approved_rows": [row for row in rows if row["status"] == audit.APPROVED],
    }
    WORK.mkdir(parents=True, exist_ok=True)
    (WORK / ("audit-applied.json" if apply else "audit-dryrun.json")).write_text(
        json.dumps(report, ensure_ascii=False, indent=1), encoding="utf-8")
    print(json.dumps({key: report[key] for key in
                      ("applied", "files", "words", "approved", "review", "rejected",
                       "duplicate")}, ensure_ascii=False))
    return report


# ------------------------------------------------------------------ reconcile
def _queued_provenance(word: str, provider: str = "") -> dict:
    """Licence/author of a queue sidecar whose picture is gone, i.e. it was promoted.

    A promoted picture loses its queue sidecar, and the index entry never carried the
    licence, so the served card would say "未署名｜CC" for a CC BY photo. The queue still
    holds every sidecar; the one whose image file is missing belongs to the promoted copy.
    """
    for sidecar in scene.review_dir().glob("*.json"):
        try:
            data = json.loads(sidecar.read_text(encoding="utf-8"))
        except (OSError, ValueError):
            continue
        if normalize_word(str(data.get("word", ""))) != word:
            continue
        if provider and data.get("provider_name") and data["provider_name"] != provider:
            continue
        if not data.get("license"):
            continue
        stem = sidecar.stem
        if any((scene.review_dir() / f"{stem}.{ext}").exists()
               for ext in ("jpg", "png", "webp", "jpeg")):
            continue
        return data
    return {}


def reconcile_slots() -> dict:
    """Re-plant approved assets that the slot file lost.

    The slot file is written by two processes (the serving API and the review tools). A
    stale whole-book write can drop a slot while the picture and its sidecar stay intact,
    which is exactly what happened to a promoted batch. The index is the source of truth,
    so anything APPROVED with a sidecar on disk and no slot is planted back in its
    recorded position instead of being re-downloaded.
    """
    scene._slots = None
    index = audit.AuditIndex(scene.index_path())
    book = scene.slot_book()
    added, kept, missing, backfilled = [], 0, [], []
    for asset, entry in index.entries.items():
        if entry.get("status") != audit.APPROVED:
            continue
        word = normalize_word(entry.get("word", "") or "")
        if not word:
            continue
        sense = int(entry.get("sense") or 0)
        key = f"{word}#s{sense}"
        slots = book.setdefault(key, [])
        sidecar = scene._meta_path(asset)
        if sidecar.exists():
            meta = json.loads(sidecar.read_text(encoding="utf-8"))
            if not meta.get("license") and meta.get("provider") == "generate":
                # Generated pictures never carried a licence because they have none to
                # carry; recording it keeps the sidecar honest instead of blank.
                meta["license"] = "AI 生成"
                meta["author"] = meta.get("author") or "WordFlow"
                sidecar.write_text(json.dumps(meta, ensure_ascii=False, indent=1),
                                   encoding="utf-8")
                backfilled.append(word)
            elif not meta.get("license"):
                provenance = _queued_provenance(word, meta.get("provider_name", ""))
                if provenance:
                    for field in ("license", "author", "source_url", "provider_name", "title"):
                        meta[field] = meta.get(field) or provenance.get(field) or ""
                    sidecar.write_text(json.dumps(meta, ensure_ascii=False, indent=1),
                                       encoding="utf-8")
                    backfilled.append(word)
        if any(slot.get("asset") == asset for slot in slots):
            kept += 1
            continue
        if not sidecar.exists():
            missing.append(asset)
            continue
        picture = scene.media_root() / f"{asset}.{meta.get('ext', 'jpg')}"
        if not picture.exists():
            missing.append(asset)
            continue
        data = picture.read_bytes()
        slot = {"asset": asset, "sha": audit.sha256_bytes(data),
                "dhash": audit.dhash_bytes(data), "status": audit.APPROVED,
                "title": meta.get("title", ""), "provider": meta.get("provider_name", "")}
        position = min(int(meta.get("slot") or len(slots)), len(slots))
        slots.insert(position, slot)
        book[key] = slots
        added.append({"word": word, "sense": sense, "asset": asset, "slot": position})
    pruned = _prune_dead_slots(book)
    if added or pruned:
        scene.persist_slots()
    parked = _prune_dead_queue(book, index)
    summary = {"checked_approved": kept + len(added) + len(missing), "already": kept,
               "replanted": len(added), "sidecar_missing": missing[:20],
               "backfilled_licence": backfilled,
               "replanted_words": [item["word"] for item in added],
               "pruned_dead_slots": len(pruned),
               "pruned_by_status": dict(Counter(item["status"] for item in pruned)),
               "pruned": pruned,
               "queue_pruned": len(parked),
               "queue_pruned_by_status": dict(Counter(item["status"] for item in parked))}
    WORK.mkdir(parents=True, exist_ok=True)
    (WORK / "reconcile.json").write_text(json.dumps(summary, ensure_ascii=False, indent=1),
                                         encoding="utf-8")
    print(json.dumps({k: summary[k] for k in ("checked_approved", "already", "replanted",
                                               "pruned_dead_slots", "pruned_by_status",
                                               "queue_pruned", "queue_pruned_by_status")},
                     ensure_ascii=False))
    return summary


def _picture_exts() -> tuple[str, ...]:
    return ("jpg", "jpeg", "png", "webp")


def _queue_live_stems(index, book: dict) -> set[str]:
    """Queue picture stems a human can still promote, directly or via a live slot.

    Queue names are ``sha[:16]``; new entries are keyed ``r`` + ``sha[:15]``, 1.7.0
    entries name their file through ``legacy_key``, and a REVIEW slot points at the
    asset id itself. Any of the three is live; a file none of them names is dead.
    """
    stems = {p.stem for p in scene.review_dir().iterdir()
             if p.suffix.lower() in {".jpg", ".jpeg", ".png", ".webp"}}
    live: set[str] = set()

    def mark(asset: str, legacy: str = "") -> None:
        names = [n for n in (asset, legacy, asset[1:] if asset[:1] in {"r", "x"} else "") if n]
        for name in names:
            for stem in stems:
                if stem == name or stem.startswith(name):
                    live.add(stem)

    for asset, entry in index.entries.items():
        if entry.get("status") == audit.REVIEW_REQUIRED:
            mark(asset, str(entry.get("legacy_key") or ""))
    for slots in book.values():
        for slot in slots:
            if slot.get("status") == audit.REVIEW_REQUIRED:
                mark(str(slot.get("asset") or ""))
    return live


def _prune_dead_queue(book: dict, index) -> list[dict]:
    """Park review-queue pictures that can never be promoted again.

    A refused candidate keeps its picture in the queue (only the index turns REJECTED),
    and old rounds left files the index never recorded. Left in place they make the
    queue look like a backlog of 278 options when only 124 are real. Pictures move with
    their same-stem sidecar; sidecars *without* a picture stay, since ``_queued_provenance``
    reads them to restore the licence of pictures already promoted.
    """
    review = scene.review_dir()
    live = _queue_live_stems(index, book)
    dead = sorted(p for p in review.iterdir()
                  if p.suffix.lower() in {".jpg", ".jpeg", ".png", ".webp"} and p.stem not in live)
    if not dead:
        return []
    dest = scene.media_root() / "_quarantine" / f"queue-dead-{time.strftime('%Y%m%d')}"
    dest.mkdir(parents=True, exist_ok=True)
    parked: list[dict] = []
    for picture in dead:
        sidecar = review / f"{picture.stem}.json"
        for source in [picture] + ([sidecar] if sidecar.exists() else []):
            target = dest / source.name
            if target.exists():
                target = dest / f"{source.stem}-{int(time.time() * 1000)}{source.suffix}"
            shutil.move(str(source), str(target))
        entry = index.entries.get("r" + picture.stem[:15]) or {}
        parked.append({"stem": picture.stem, "status": entry.get("status", "orphan"),
                       "word": entry.get("word")})
    return parked


def _prune_dead_slots(book: dict) -> list[dict]:
    """Drop non-approved slots whose picture is no longer anywhere it can be served from.

    A REVIEW slot whose picture still sits in the review queue is kept: a human can still
    promote it. A REJECTED slot, or a REVIEW slot whose file was quarantined by a refetch,
    can never be promoted again and only makes ``report`` count ghosts. Approved slots are
    never touched here (reconcile re-plants them above instead).
    """
    removed: list[dict] = []
    for key in list(book):
        alive: list[dict] = []
        for slot in book[key]:
            status = slot.get("status")
            asset = str(slot.get("asset") or "")
            if status == audit.APPROVED:
                alive.append(slot)
                continue
            in_library = any((scene.media_root() / f"{asset}.{ext}").exists()
                             for ext in _picture_exts())
            in_queue = any((scene.review_dir() / f"{asset}.{ext}").exists()
                           for ext in _picture_exts())
            if status == audit.REVIEW_REQUIRED and (in_library or in_queue):
                alive.append(slot)
                continue
            removed.append({"key": key, "asset": asset, "status": status})
        if alive:
            book[key] = alive
        else:
            book.pop(key, None)
    return removed


# ------------------------------------------------------------------ human/vision review
def _promote(index, book: dict, asset: str, entry: dict, reviewer: str,
             note: str) -> str:
    """Turn one human-approved REVIEW_REQUIRED picture into a served slot.

    1.7.1 only let a human *withdraw* a picture; the review queue had no way back into
    the library, so 299 queued pictures could never be served even after being looked
    at. This path is the other half: the picture is re-measured, deduplicated against
    the slots of the same sense, planted under its asset id and recorded as APPROVED
    with the reviewer's own words in the audit trail.
    """
    from PIL import Image

    path = scene.find_asset_file(asset, entry)
    if path is None:
        return "file-missing"
    # The queue keeps its own sidecar with licence and author; the index entry only has a
    # title. Without it a promoted picture would be served as "未署名｜CC", which is a
    # fabricated attribution for a real CC BY photo.
    sidecar = path.with_suffix(".json")
    provenance: dict = {}
    if sidecar.exists():
        try:
            provenance = json.loads(sidecar.read_text(encoding="utf-8"))
        except ValueError:
            provenance = {}
    word = normalize_word(entry.get("word", "") or "")
    if not word:
        return "no-word"
    sense = int(entry.get("sense") or 0)
    data = path.read_bytes()
    sha = audit.sha256_bytes(data)
    dhash = audit.dhash_bytes(data)
    slots = book.setdefault(f"{word}#s{sense}", [])
    if any(slot.get("asset") != asset and (slot.get("sha") == sha
                                            or audit.hamming(dhash, slot.get("dhash", "")) <= 6)
           for slot in slots if slot.get("sha") or slot.get("dhash")):
        return "duplicate"
    try:
        with Image.open(path) as opened:
            width, height = opened.size
    except Exception:  # noqa: BLE001 - unreadable file must not be promoted
        return "unreadable"
    ext = path.suffix.lstrip(".").lower()
    licence = entry.get("license") or provenance.get("license") or ""
    if not licence and (entry.get("provider") or provenance.get("provider")) != "generate":
        return "no-licence"
    slot = len(slots)
    # Never take an id the disk still owns: a slot that the book lost is exactly how a
    # promoted photo was once overwritten by the next promote/refetch run.
    slot, new_asset = scene._free_slot(word, sense, start=slot)
    reason = scene.protection_reason(new_asset)
    if reason:
        return f"protected:{reason}"
    target = scene.media_root() / f"{new_asset}.{ext}"
    shutil.copy2(path, target)
    meta = {
        "key": new_asset, "asset_id": new_asset, "word": word, "sense": sense, "slot": slot,
        "ext": ext, "bytes": len(data),
        "provider": entry.get("provider") or provenance.get("provider") or "search",
        "provider_name": (entry.get("source") or provenance.get("provider_name")
                          or entry.get("provider_name") or ""),
        "license": licence,
        "author": entry.get("author") or provenance.get("author") or "",
        "source_url": (entry.get("url") or provenance.get("source_url") or ""),
        "title": entry.get("title") or provenance.get("title") or "",
        "width": width, "height": height, "created_at": int(time.time()),
        "pipeline": scene.PIPELINE_VERSION,
        "audit_status": audit.APPROVED,
        "audit_score": entry.get("score"),
        "audit_reasons": list(entry.get("reasons") or []) + [f"review:{reviewer}:{note}"],
        "audit_source": f"review-{reviewer}",
        "reviewed_from": asset,
    }
    scene._meta_path(new_asset).write_text(json.dumps(meta, ensure_ascii=False, indent=1),
                                           encoding="utf-8")
    slots.append({"asset": new_asset, "sha": sha, "dhash": dhash,
                  "status": audit.APPROVED, "title": meta["title"],
                  "provider": meta["provider_name"]})
    outcome = audit.Outcome(audit.APPROVED, float(entry.get("score") or 1.0),
                            meta["audit_reasons"], sha, dhash)
    index.record(new_asset, outcome, {"word": word, "sense": sense, "slot": slot,
                                      "title": meta["title"], "source": meta["provider_name"],
                                      "reviewer": reviewer})
    index.entries.pop(asset, None)
    path.unlink()
    # The promoted copy now has its own sidecar; leaving the queue picture's sidecar
    # behind would leave an orphan .json with no picture in the library.
    old_sidecar = path.with_suffix(".json")
    if old_sidecar.exists():
        old_sidecar.unlink()
    return new_asset


def run_review(overrides_file: Path) -> dict:
    """Apply review verdicts from a JSON list of {"word": ..., "reason": ...}.

    Nothing here is invented: each entry must name a word whose asset is currently
    APPROVED, and the picture is withdrawn from the slot list so the word is served
    again only after a fresh, auditable candidate.
    """
    payload = json.loads(Path(overrides_file).read_text(encoding="utf-8"))
    reviewer = payload.get("reviewer", "unknown")
    rejects = payload.get("rejects", [])
    accepts = payload.get("accepts", [])
    index = audit.AuditIndex(scene.index_path())
    book = scene.slot_book()
    promoted = []
    for item in accepts:
        asset = (item.get("asset") or "").strip()
        entry = index.entries.get(asset) or {}
        if not asset or entry.get("status") != audit.REVIEW_REQUIRED:
            promoted.append({"asset": asset, "result": "not-queued"})
            continue
        result = _promote(index, book, asset, entry, reviewer, item.get("note", ""))
        promoted.append({"asset": asset, "word": entry.get("word"), "result": result})
    withdrawn = []
    for item in rejects:
        queued = (item.get("asset") or "").strip()
        if queued:
            # A queue picture is refused by its own key: it never was a slot, so the only
            # way to tell the pipeline "this one is wrong" is to demote that index entry
            # and park the file in quarantine, exactly like a wrong served picture.
            entry = index.entries.get(queued) or {}
            if entry.get("status") != audit.REVIEW_REQUIRED:
                withdrawn.append({"asset": queued, "result": "not-queued"})
                continue
            path = scene.find_asset_file(queued, entry)
            index.record(queued, audit.Outcome(audit.REJECTED_SEMANTIC, 0.0,
                                               [f"review:{reviewer}:{item.get('reason', '')}"]),
                         {"word": entry.get("word"), "sense": entry.get("sense"),
                          "title": entry.get("title"), "source": entry.get("source"),
                          "legacy_key": entry.get("legacy_key"), "reviewed": True})
            if path is not None:
                target = scene.media_root() / "_quarantine" / path.name
                target.parent.mkdir(parents=True, exist_ok=True)
                shutil.move(str(path), str(target))
                # The sidecar carries licence/author and the audit trail; it belongs to the
                # quarantined picture, not left behind as an orphan in the library.
                for side in {path.with_suffix(".json"), meta_path(queued)}:
                    if not side.exists():
                        continue
                    dest = target.with_name(side.name)
                    if dest.exists():
                        dest = target.with_name(
                            f"{side.stem}-{int(time.time() * 1000)}{side.suffix}")
                    shutil.move(str(side), str(dest))
            for key in list(book):
                kept = [slot for slot in book[key] if slot.get("asset") != queued]
                if len(kept) != len(book[key]):
                    if kept:
                        book[key] = kept
                    else:
                        book.pop(key)
            withdrawn.append({"asset": queued, "word": entry.get("word"),
                              "result": "quarantined"})
            continue
        word = normalize_word(item["word"])
        key = f"{word}#s0"
        slots = book.get(key, [])
        if not slots:
            withdrawn.append({"word": word, "result": "no-slot"})
            continue
        for slot in slots:
            asset = slot["asset"]
            ext = "jpg"
            if meta_path(asset).exists():
                meta = json.loads(meta_path(asset).read_text(encoding="utf-8"))
                ext = meta.get("ext", "jpg")
                meta["audit_status"] = audit.REJECTED_SEMANTIC
                meta["audit_reasons"] = meta.get("audit_reasons", []) + [
                    f"review:{reviewer}:{item.get('reason', '')}"]
                meta["audit_source"] = f"review-{reviewer}"
                meta_path(asset).write_text(json.dumps(meta, ensure_ascii=False, indent=1),
                                            encoding="utf-8")
            path = scene.media_root() / f"{asset}.{ext}"
            if path.exists():
                target = scene.media_root() / "_quarantine" / path.name
                target.parent.mkdir(parents=True, exist_ok=True)
                shutil.move(str(path), str(target))
            sidecar = meta_path(asset)
            if sidecar.exists():
                target = scene.media_root() / "_quarantine" / sidecar.name
                target.parent.mkdir(parents=True, exist_ok=True)
                shutil.move(str(sidecar), str(target))
            index.record(asset, audit.Outcome(audit.REJECTED_SEMANTIC, 0.0,
                                              [f"review:{reviewer}:{item.get('reason', '')}"]),
                         {"word": word, "sense": 0, "title": slot.get("title")})
        book.pop(key, None)
        withdrawn.append({"word": word, "result": "withdrawn"})
    scene.persist_slots()
    index.save()
    kept = {"not-queued", "duplicate", "file-missing", "unreadable", "no-word", "no-licence"}
    summary = {"reviewer": reviewer, "requested": len(rejects),
               "withdrawn": sum(1 for item in withdrawn
                                if item["result"] in {"withdrawn", "quarantined"}),
               "missing": [item for item in withdrawn
                           if item["result"] not in {"withdrawn", "quarantined"}][:40],
               "accepted": len(accepts),
               "promoted": sum(1 for item in promoted if item["result"] not in kept),
               "promote_skipped": [item for item in promoted if item["result"] in kept][:40]}
    WORK.mkdir(parents=True, exist_ok=True)
    (WORK / "review-applied.json").write_text(json.dumps(summary, ensure_ascii=False, indent=1),
                                              encoding="utf-8")
    print(json.dumps(summary, ensure_ascii=False))
    return summary


# ------------------------------------------------------------------ prefetch
async def run_prefetch(limit: int, offset: int, report_name: str,
                       stride: int = 1, include_function: bool = False,
                       retry_file: str = "") -> dict:
    manifest_path = WORK / "manifest.json"
    if not manifest_path.exists():
        build_manifest()
    manifest = json.loads(manifest_path.read_text(encoding="utf-8"))
    if retry_file:
        # A word that failed only because a source was cooling was never really tried.
        # Re-running those at the end of the batch turns a 50% failure rate into yield
        # without touching the audit thresholds.
        previous = json.loads((WORK / retry_file).read_text(encoding="utf-8"))
        cooled = {item["word"] for item in previous["results"]
                  if item["status"] != audit.APPROVED and "cooling" in (item.get("error") or "")}
        rows = {row["word"]: row for row in manifest["words_detail"]}
        pending = [rows[word] for word in cooled if word in rows
                   and not rows[word]["assets"]["approved"]]
        pending = pending[:limit]
    else:
        pending = [row for row in manifest["words_detail"]
                   if not row["assets"]["approved"] and not row["assets"]["review"]]
        if not include_function:
            pending = [row for row in pending if row.get("scope") != "function"]
        if stride > 1:
            # Striding keeps one batch spread across the alphabet instead of spending the
            # whole budget on the first letter, which is where the unillustratable words sit.
            pending = pending[::stride]
        pending = pending[offset: offset + limit]

    checkpoint = WORK / "prefetch-checkpoint.json"
    done = json.loads(checkpoint.read_text(encoding="utf-8")) if checkpoint.exists() else {}
    scene._slots = None
    results = []
    started = time.time()
    for number, row in enumerate(pending, start=1):
        word = row["word"]
        if retry_file:
            # In a retry pass the whole point is to hit a source that was cooling, so wait
            # for the cooldown instead of walking straight back into the same 403.
            for _ in range(20):
                if not any(state.get("cooling")
                           for state in scene.source_health().values()):
                    break
                await asyncio.sleep(3)
        sense = row["senses"][0] if row["senses"] else {"sense": 0, "meaning_zh": ""}
        request = scene.SceneImageRequest(word=word, sense=sense["sense"],
                                          meaning_zh=sense["meaning_zh"][:120])
        at = time.time()
        try:
            meta = await scene.provide(request)
            outcome = meta.get("audit_status")
            entry = {"word": word, "status": outcome, "provider": meta.get("provider_name"),
                     "title": meta.get("title"), "key": meta.get("key"),
                     "ms": int((time.time() - at) * 1000)}
        except Exception as error:  # noqa: BLE001 - one word must not stop 200
            entry = {"word": word, "status": "FAILED",
                     "error": f"{type(error).__name__}:{getattr(error, 'message', error)}",
                     "ms": int((time.time() - at) * 1000)}
        results.append(entry)
        done[word] = entry
        if number % 10 == 0:
            checkpoint.write_text(json.dumps(done, ensure_ascii=False), encoding="utf-8")
            status = Counter(item["status"] for item in results)
            print(f"{number}/{len(pending)} {dict(status)}", flush=True)

    checkpoint.write_text(json.dumps(done, ensure_ascii=False), encoding="utf-8")
    summary = {
        "pipeline": scene.PIPELINE_VERSION,
        "audit_mode": settings.scene_audit_mode,
        "requested": len(pending),
        "counts": dict(Counter(item["status"] for item in results)),
        "providers": dict(Counter(item.get("provider") for item in results)),
        "seconds": round(time.time() - started, 1),
        "avg_ms": int(sum(item["ms"] for item in results) / max(1, len(results))),
        "failures": [item for item in results if item["status"] != audit.APPROVED][:30],
        "source_health": scene.source_health(),
        "clip": audit.clip_status(),
        "results": results,
    }
    (WORK / report_name).write_text(json.dumps(summary, ensure_ascii=False, indent=1),
                                    encoding="utf-8")
    print(json.dumps({key: summary[key] for key in
                      ("requested", "counts", "providers", "seconds", "avg_ms")},
                     ensure_ascii=False))
    return summary


# ------------------------------------------------------------------ single-word refetch
async def run_refetch(words: list[str], force: bool = False, dry_run: bool = False) -> dict:
    """Re-fetch only the words the operator names — never a batch.

    The default is "refuse": a word whose slot already holds an APPROVED picture is not
    touched unless ``--force`` is passed, because that picture is what learners see and
    the previous accident (a generated fallback reusing an approved asset id) destroyed
    three of them. Replacement is reversible: the old file and its sidecar move to
    ``_quarantine/refetch-<date>/`` instead of being deleted, and the index records the
    retirement, so a wrong call can be undone by hand.
    """
    results: list[dict] = []
    stamp = time.strftime("%Y%m%d")
    trash = scene.media_root() / "_quarantine" / f"refetch-{stamp}"
    scene._slots = None
    for raw in words:
        # Re-read per word: provide() records the new candidate from its own index instance,
        # and a snapshot loaded once before the loop would write that record away again.
        index = audit.AuditIndex(scene.index_path())
        word = normalize_word(raw)
        if not word:
            results.append({"word": raw, "result": "bad-word"})
            continue
        key = f"{word}#s0"
        book = list(scene.slot_book().get(key, []))
        approved = [slot for slot in book if slot.get("status") == audit.APPROVED]
        if approved and not force:
            results.append({"word": word, "result": "protected-approved",
                            "detail": "该词已有 APPROVED 配图，默认拒绝替换；确需替换请显式 --force"})
            continue
        if dry_run:
            results.append({"word": word, "result": "would-refetch",
                            "slots": len(book), "approved": len(approved)})
            continue
        retired = []
        for slot in book:
            asset = slot.get("asset") or ""
            path = scene.find_asset_file(asset, slot) if asset else None
            if path is not None:
                trash.mkdir(parents=True, exist_ok=True)
                target = trash / path.name
                if target.exists():
                    target = trash / f"{path.stem}-{int(time.time() * 1000)}{path.suffix}"
                shutil.move(str(path), str(target))
                sidecar = path.with_suffix(".json")
                if sidecar.exists():
                    shutil.move(str(sidecar), str(target.with_suffix(".json")))
            if asset:
                index.record(asset, audit.Outcome(audit.REJECTED_SEMANTIC, 0.0,
                                                  ["refetch:retired"]),
                             {"word": word, "sense": 0, "title": slot.get("title")})
                retired.append(asset)
        scene.slot_book()[key] = []
        scene.persist_slots(key)
        index.save()
        request = scene.SceneImageRequest(word=word, sense=0, variant=0)
        try:
            meta = await scene.provide(request)
            results.append({"word": word, "result": "refetched",
                            "asset": meta.get("asset_id"),
                            "status": meta.get("audit_status"),
                            "provider": meta.get("provider_name"),
                            "retired": retired})
        except Exception as error:  # noqa: BLE001 - one word must not stop the list
            results.append({"word": word, "result": "empty", "retired": retired,
                            "detail": f"{type(error).__name__}:"
                                      f"{getattr(error, 'message', error)}"})
    summary = {"requested": len(words), "force": force,
               "counts": dict(Counter(item["result"] for item in results)),
               "quarantine": str(trash), "results": results}
    WORK.mkdir(parents=True, exist_ok=True)
    (WORK / "refetch.json").write_text(json.dumps(summary, ensure_ascii=False, indent=1),
                                       encoding="utf-8")
    print(json.dumps({k: summary[k] for k in ("requested", "force", "counts")},
                     ensure_ascii=False))
    return summary


# ------------------------------------------------------------------ tighten gate
def run_tighten(apply: bool = False) -> dict:
    """Demote auto-approved pictures whose titles document an occasion, not the word.

    Only entries that were approved by the label gate are touched: a human verdict
    (``review:*`` in reasons) outranks the heuristic and is left alone. Without ``--apply``
    this is a dry run, so the list can be read before anything changes.
    """
    scene._slots = None
    index = audit.AuditIndex(scene.index_path())
    slots = scene.slot_book()
    hits: list[dict] = []
    touched_keys: set[str] = set()
    for asset, entry in list(index.entries.items()):
        if entry.get("status") != audit.APPROVED:
            continue
        reasons = [str(r) for r in entry.get("reasons") or []]
        if any(reason.startswith("review:") for reason in reasons):
            continue
        side = scene._meta_path(asset)
        meta = json.loads(side.read_text(encoding="utf-8")) if side.exists() else {}
        noise = audit.title_noise_reasons(meta.get("title") or entry.get("title") or "")
        if not noise:
            continue
        row = {"asset": asset, "word": entry.get("word"),
               "title": meta.get("title") or entry.get("title"), "reasons": noise}
        hits.append(row)
        if not apply:
            continue
        entry["status"] = audit.REVIEW_REQUIRED
        entry["reasons"] = reasons + noise + ["gate:title-noise", "gate:tighten-1217"]
        if side.exists():
            meta["audit_status"] = audit.REVIEW_REQUIRED
            side.write_text(json.dumps(meta, ensure_ascii=False, indent=1), encoding="utf-8")
        key = f"{normalize_word(entry.get('word') or '')}#s{int(entry.get('sense') or 0)}"
        for slot in slots.get(key, []):
            if slot.get("asset") == asset:
                slot["status"] = audit.REVIEW_REQUIRED
        touched_keys.add(key)
    if apply:
        index.save()
        for key in sorted(touched_keys):
            scene.persist_slots(key)
    summary = {"apply": apply, "demoted": len(hits), "hits": hits}
    WORK.mkdir(parents=True, exist_ok=True)
    (WORK / "tighten.json").write_text(json.dumps(summary, ensure_ascii=False, indent=1),
                                       encoding="utf-8")
    print(json.dumps({"apply": apply, "demoted": len(hits),
                      "words": [h["word"] for h in hits]}, ensure_ascii=False))
    return summary


# ------------------------------------------------------------------ report
def run_report() -> dict:
    manifest = json.loads((WORK / "manifest.json").read_text(encoding="utf-8")) \
        if (WORK / "manifest.json").exists() else build_manifest()
    index = audit.AuditIndex(scene.index_path())
    statuses = Counter(entry.get("status") for entry in index.entries.values())
    totals = manifest["totals"]
    pending_tasks = sum(1 for row in manifest["words_detail"]
                        if row["status"] in {"待建设", "待复核", "已拒绝"})
    summary = {
        "words": totals["words"],
        "senses": totals["senses"],
        "words_illustratable": totals["words_illustratable"],
        "senses_illustratable": totals["senses_illustratable"],
        "words_function_only": totals["words_function_only"],
        "words_with_approved_picture": totals["words_with_approved_picture"],
        "senses_with_approved_picture": totals["senses_with_approved_picture"],
        "word_coverage": totals["word_coverage"],
        "sense_coverage": totals["sense_coverage"],
        "word_coverage_illustratable": totals["word_coverage_illustratable"],
        "sense_coverage_illustratable": totals["sense_coverage_illustratable"],
        "words_still_open": pending_tasks,
        "verdicts": dict(statuses),
        "clip": audit.clip_status(),
    }
    print(json.dumps(summary, ensure_ascii=False, indent=1))
    return summary


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("command", choices=["manifest", "audit", "prefetch", "report",
                                            "review", "reconcile", "refetch", "tighten"])
    parser.add_argument("--apply", action="store_true")
    parser.add_argument("--limit", type=int, default=50)
    parser.add_argument("--offset", type=int, default=0)
    parser.add_argument("--name", default="prefetch.json")
    parser.add_argument("--file", default="")
    parser.add_argument("--stride", type=int, default=1)
    parser.add_argument("--function-words", action="store_true",
                        help="include unaesthetic function words (audits the fallback path)")
    parser.add_argument("--retry-file", default="",
                        help="re-run only the words that failed because a source was cooling")
    parser.add_argument("--words", default="",
                        help="refetch: comma-separated words; no wildcard, no batch")
    parser.add_argument("--force", action="store_true",
                        help="refetch: replace a slot that already holds an APPROVED picture")
    parser.add_argument("--dry-run", action="store_true",
                        help="refetch: report what would be retired without touching files")
    args = parser.parse_args()
    if args.command == "manifest":
        build_manifest()
    elif args.command == "audit":
        run_audit(args.apply)
    elif args.command == "review":
        run_review(Path(args.file))
    elif args.command == "reconcile":
        reconcile_slots()
    elif args.command == "tighten":
        run_tighten(args.apply)
    elif args.command == "refetch":
        words = [part.strip() for part in args.words.split(",") if part.strip()]
        if not words:
            parser.error("refetch 需要 --words address,measure,burger")
        asyncio.run(run_refetch(words, force=args.force, dry_run=args.dry_run))
    elif args.command == "prefetch":
        asyncio.run(run_prefetch(args.limit, args.offset, args.name,
                                 stride=args.stride, include_function=args.function_words,
                                 retry_file=args.retry_file))
    else:
        run_report()


if __name__ == "__main__":
    main()


