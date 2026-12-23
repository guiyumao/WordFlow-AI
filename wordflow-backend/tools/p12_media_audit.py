#!/usr/bin/env python3
"""P12 媒体审计与资源校验工具（只读扫描，不修改任何业务文件）。

用法（从项目根目录）：
  python wordflow-backend/tools/p12_media_audit.py
输出到 docs/acceptance/P12/：
  media-inventory.json    逐资源/逐绑定媒体清单（含 sceneId、内容版本、词义、阶段、句子指纹、校验值、授权、审核状态）
  source-license-table.csv 来源与授权表（P12 已验证资源 + legacy 资产 + 缓存）
  mismatch-missing.json   错配/缺失/损坏/重复/未核实授权清单
  audit-summary.json      覆盖率与统计汇总（全部按当前清单和文件实时重算）
退出码：0 = 无错配/缺失/损坏；1 = 存在需要处理的错误（仍会写出报告）。
"""
from __future__ import annotations
import csv, hashlib, io, json, math, re, struct, sys, wave
from collections import Counter, defaultdict
from datetime import datetime, timezone
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
BACKEND = ROOT / "wordflow-backend"
OUT = ROOT / "docs" / "acceptance" / "P12"
OUT.mkdir(parents=True, exist_ok=True)

def sha256_file(p: Path) -> str:
    h = hashlib.sha256()
    with p.open("rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            h.update(chunk)
    return h.hexdigest()

def sentence_fp(sentence: str) -> str:
    norm = " ".join(str(sentence or "").strip().lower().split())
    return hashlib.sha256(norm.encode("utf-8")).hexdigest()[:16]

def read_json(p: Path, default):
    try:
        return json.loads(p.read_text(encoding="utf-8"))
    except Exception:
        return default

def file_decode_check(p: Path, kind: str) -> list[str]:
    """对真实文件做解码/魔数校验，返回问题列表（空 = 通过）。"""
    issues: list[str] = []
    if not p.exists() or not p.is_file():
        return ["missing_file"]
    if p.stat().st_size == 0:
        return ["empty_file"]
    head = p.read_bytes()[:32]
    if kind == "image":
        try:
            from PIL import Image
            with Image.open(p) as im:
                im.verify()
            with Image.open(p) as im2:
                w, h = im2.size
                im2.load()
            if not (16 <= w <= 8192 and 16 <= h <= 8192):
                issues.append("dimensions_out_of_range")
        except Exception:
            issues.append("image_decode_failed")
    elif kind == "audio":
        if p.suffix.lower() == ".wav":
            try:
                with wave.open(str(p), "rb") as w:
                    if w.getnframes() <= 0 or w.getframerate() <= 0:
                        issues.append("wav_empty")
            except Exception:
                issues.append("wav_decode_failed")
        elif p.suffix.lower() == ".mp3":
            if not (head.startswith(b"ID3") or head[:2] in (b"\xff\xfb", b"\xff\xf3", b"\xff\xf2")):
                issues.append("mp3_magic_invalid")
        elif p.suffix.lower() == ".ogg":
            if not head.startswith(b"OggS"):
                issues.append("ogg_magic_invalid")
        else:
            issues.append("unknown_audio_format")
    elif kind == "video":
        if p.suffix.lower() == ".mp4":
            if b"ftyp" not in head:
                issues.append("mp4_ftyp_missing")
        elif p.suffix.lower() == ".webm":
            if not head.startswith(b"\x1a\x45\xdf\xa3"):
                issues.append("webm_magic_invalid")
        else:
            issues.append("unknown_video_format")
    return issues

missing, mismatches, corrupted, duplicates, unverified = [], [], [], [], []

# ---------- 1. P12 文件型媒体库与发布场景 ----------
lib = read_json(BACKEND / "p12_data" / "library.json", {"assets": {}})
scdat = read_json(BACKEND / "p12_data" / "scenes.json", {"scenes": {}})
assets = lib.get("assets", {})
scenes = scdat.get("scenes", {})

inventory = []
p12_file_hashes: dict[str, list[str]] = defaultdict(list)
asset_report = {}
for aid, a in sorted(assets.items()):
    versions = a.get("versions", [])
    vrep = []
    for v in versions:
        fp = BACKEND / "p12_data" / "files" / aid / f"v{v['version']}.{v['ext']}"
        real_sha = sha256_file(fp) if fp.exists() else None
        decl_sha = v.get("sha256")
        dec_issues = file_decode_check(fp, a.get("type", ""))
        size_ok = fp.exists() and fp.stat().st_size == v.get("size")
        if not fp.exists():
            missing.append({"scope": "p12_asset", "asset_id": aid, "version": v["version"], "reason": "file_missing", "expected": str(fp.relative_to(ROOT))})
        elif real_sha != decl_sha:
            corrupted.append({"scope": "p12_asset", "asset_id": aid, "version": v["version"], "reason": "sha256_mismatch_declared_vs_disk"})
        if dec_issues:
            corrupted.append({"scope": "p12_asset", "asset_id": aid, "version": v["version"], "reason": ",".join(dec_issues)})
        if not size_ok and fp.exists():
            corrupted.append({"scope": "p12_asset", "asset_id": aid, "version": v["version"], "reason": "size_mismatch"})
        if real_sha:
            p12_file_hashes[real_sha].append(f"{aid}@v{v['version']}")
        lacks_auth = not all(str(v.get(k) or "").strip() for k in ("source", "author", "license", "license_basis"))
        if lacks_auth:
            unverified.append({"scope": "p12_asset", "asset_id": aid, "version": v["version"], "missing": [k for k in ("source", "author", "license", "license_basis") if not str(v.get(k) or "").strip()]})
        if a.get("type") == "image" and not str(v.get("alt_text") or "").strip():
            unverified.append({"scope": "p12_asset", "asset_id": aid, "version": v["version"], "missing": ["alt_text"]})
        vrep.append({
            "version": v["version"], "file": str(fp.relative_to(ROOT)) if fp.exists() else None, "exists": fp.exists(),
            "declared_size": v.get("size"), "disk_size": fp.stat().st_size if fp.exists() else None,
            "sha256_declared": decl_sha, "sha256_disk": real_sha, "sha256_ok": bool(real_sha and real_sha == decl_sha),
            "format": v.get("format"), "mime": v.get("mime"), "language": v.get("language"),
            "width": v.get("width"), "height": v.get("height"), "duration_ms": v.get("duration_ms"),
            "review_status": v.get("review_status"), "offline_ok": bool(v.get("offline_ok")),
            "license": v.get("license"), "license_basis": v.get("license_basis"), "source": v.get("source"), "author": v.get("author"),
            "decode_issues": dec_issues,
            "model_generated": v.get("origin") == "model_generated", "origin": v.get("origin"),
        })
    asset_report[aid] = {
        "type": a.get("type"), "title": a.get("title"), "status": a.get("status"), "current_version": a.get("current_version"),
        "license_revoked": bool(a.get("license_revoked")), "withdrawn": bool(a.get("withdrawn")), "versions": vrep,
    }

for h, refs in p12_file_hashes.items():
    if len(refs) > 1:
        expected_copy = any("a-fault-" in r for r in refs) and all(("fault" in r or "故障" in str(asset_report.get(r.split("@")[0], {}).get("title") or "") or "测试" in str(asset_report.get(r.split("@")[0], {}).get("title") or "")) for r in refs)
        duplicates.append({"scope": "p12_asset", "sha256": h, "refs": refs, "expected_test_copy": expected_copy,
                           "note": "故障回退验收专用副本（仅隔离测试库，不上公开资源）" if expected_copy else "需确认是否重复上传"})

# 逐场景、逐阶段、逐句子检查绑定
scene_summary = []
for sid, s in sorted(scenes.items()):
    releases = s.get("releases", [])
    active_v = s.get("active_version")
    active_rel = next((r for r in releases if r.get("version") == active_v), None)
    snap = active_rel.get("snapshot", {}) if active_rel else {}
    stages = snap.get("stages", {})
    bindings = snap.get("bindings", [])
    sent_fps = {k: sentence_fp(v.get("sentence", "")) for k, v in stages.items()}
    active_bs = []
    for b in bindings:
        aid, av = b.get("asset_id"), b.get("asset_version")
        a = assets.get(aid)
        v = next((x for x in (a or {}).get("versions", []) if x.get("version") == av), None)
        fp_file = BACKEND / "p12_data" / "files" / str(aid) / f"v{av}.{v['ext']}" if v else None
        binding_issues = []
        if not s.get("active_version"):
            binding_issues.append("scene_not_published")
        if not a:
            binding_issues.append("asset_missing")
        if a and not v:
            binding_issues.append("asset_version_missing")
        stage = b.get("stage")
        if stage not in stages:
            binding_issues.append("stage_unknown")
        elif b.get("sentence_fp") != sent_fps.get(stage):
            binding_issues.append("sentence_fingerprint_mismatch")
        if a and v:
            if a.get("license_revoked"):
                binding_issues.append("license_revoked")
            if a.get("withdrawn"):
                binding_issues.append("asset_withdrawn")
            if v.get("review_status") != "approved":
                binding_issues.append(f"asset_version_not_approved:{v.get('review_status')}")
            if a.get("type") != b.get("role"):
                binding_issues.append("role_type_mismatch")
            lacks = [k for k in ("source", "author", "license", "license_basis") if not str(v.get(k) or "").strip()]
            if lacks:
                binding_issues.append("license_metadata_missing:" + ",".join(lacks))
            if b.get("role") == "image" and not str(v.get("alt_text") or "").strip():
                binding_issues.append("alt_text_missing")
            if b.get("role") == "video":
                if b.get("start_ms") is None or b.get("end_ms") is None or int(b["start_ms"]) >= int(b["end_ms"]):
                    binding_issues.append("video_range_invalid")
                if not (0 <= int(b["start_ms"]) and int(b["end_ms"]) <= int(v.get("duration_ms") or 0) + 50):
                    binding_issues.append("video_range_out_of_duration")
            if fp_file and not fp_file.exists():
                binding_issues.append("file_missing")
            if fp_file and fp_file.exists() and sha256_file(fp_file) != v.get("sha256"):
                binding_issues.append("file_checksum_mismatch")
            if fp_file and fp_file.exists():
                dec = file_decode_check(fp_file, a.get("type", ""))
                if dec:
                    binding_issues.append("file_decode:" + ",".join(dec))
        if binding_issues:
            mismatches.append({"scope": "p12_binding", "scene_id": sid, "scene_active_version": active_v, "stage": stage,
                               "sentence_fp": b.get("sentence_fp"), "asset_id": aid, "asset_version": av, "issues": binding_issues})
        active_bs.append({
            "binding_id": b.get("binding_id"), "stage": stage, "role": b.get("role"), "sentence_fp": b.get("sentence_fp"),
            "sentence": stages.get(stage, {}).get("sentence"), "order": b.get("order"), "start_ms": b.get("start_ms"), "end_ms": b.get("end_ms"),
            "asset_id": aid, "asset_version": av, "state": "ok" if not binding_issues else "issue", "issues": binding_issues,
        })
        inventory.append({
            "scope": "p12_published_binding",
            "scene_id": sid, "scene_content_version": active_v, "scene_title": snap.get("title"), "word": snap.get("word"),
            "sense_id": snap.get("sense_id"), "meaning_zh": snap.get("meaning_zh"), "stage": stage,
            "sentence": stages.get(stage, {}).get("sentence"), "sentence_fp": b.get("sentence_fp"),
            "asset_id": aid, "asset_version": av, "type": b.get("role"),
            "format": v.get("format") if v else None, "mime": v.get("mime") if v else None, "file_size": v.get("size") if v else None,
            "language": v.get("language") if v else None, "sha256": v.get("sha256") if v else None,
            "source": v.get("source") if v else None, "author": v.get("author") if v else None,
            "license": v.get("license") if v else None, "license_basis": v.get("license_basis") if v else None,
            "origin": v.get("origin") if v else None, "alt_text": v.get("alt_text") if v else None,
            "subtitles": v.get("subtitles") if v else None,
            "review_status": v.get("review_status") if v else None,
            "license_revoked": bool(a.get("license_revoked")) if a else None, "withdrawn": bool(a.get("withdrawn")) if a else None,
            "published_at": active_rel.get("at") if active_rel else None, "active_version": active_v,
            "offline_ok": bool(v.get("offline_ok")) if v else None, "binding_state": "ok" if not binding_issues else "issue",
            "start_ms": b.get("start_ms"), "end_ms": b.get("end_ms"), "binding_id": b.get("binding_id"), "order": b.get("order"),
        })
    # 同一场景不同阶段是否用相同词头/不同句子绑定不同资源（P12-02 检查）
    fp_to_assets = defaultdict(set)
    for b in active_bs:
        if b["stage"] in stages:
            fp_to_assets[b["sentence_fp"]].add((b["asset_id"], b["asset_version"], b["role"]))
    stage_summary = {}
    for k, fp in sent_fps.items():
        bs = [b for b in active_bs if b["stage"] == k]
        stage_summary[k] = {"sentence_fp": fp, "binding_count": len(bs), "assets": [f"{b['asset_id']}@v{b['asset_version']}:{b['role']}" for b in bs]}
    scene_summary.append({
        "scene_id": sid, "title": s.get("title"), "word": s.get("word"), "sense_id": s.get("sense_id"), "meaning_zh": s.get("meaning_zh"),
        "status": s.get("status"), "active_version": active_v, "revision": s.get("revision"),
        "release_count": len(releases), "releases": [{"version": r.get("version"), "at": r.get("at"), "restored_from": r.get("restored_from"),
                                                       "title": r.get("snapshot", {}).get("title"), "bindings": len(r.get("snapshot", {}).get("bindings", []))} for r in releases],
        "stages": stage_summary,
        "different_sentences": len(set(sent_fps.values())),
        "active_bindings": active_bs,
        "legacy_or_draft_reason": None if active_rel else f"status={s.get('status')}（无 active release，仅草稿/已下架，不进入学习端）",
    })

# ---------- 2. Android 随包资源（legacy，未绑定 P12 scene/version/sense） ----------
legacy_photos_manifest = read_json(ROOT / "app/src/main/assets/scene_photos/manifest.json", [])
if isinstance(legacy_photos_manifest, dict):
    legacy_photos_manifest = legacy_photos_manifest.get("items", legacy_photos_manifest.get("photos", []))
legacy_photo_rows = []
photo_hashes: dict[str, list[str]] = defaultdict(list)
for e in legacy_photos_manifest:
    rel = e.get("file") or e.get("path")
    cands = [ROOT / "app/src/main/assets/scene_photos" / rel, ROOT / "app/src/main/assets" / rel, ROOT / rel] if rel else []
    fp = next((c for c in cands if c.exists()), None)
    issues = []
    sha = None
    if not fp:
        issues.append("file_missing"); missing.append({"scope": "legacy_scene_photos", "file": rel, "phrase": e.get("phrase"), "reason": "file_missing"})
    else:
        sha = sha256_file(fp)
        photo_hashes[sha].append(rel)
        dec = file_decode_check(fp, "image")
        if dec:
            issues.append("decode:" + ",".join(dec)); corrupted.append({"scope": "legacy_scene_photos", "file": rel, "issues": dec})
    lacks = [k for k in ("author", "license", "source") if not str(e.get(k) or "").strip()]
    if lacks:
        unverified.append({"scope": "legacy_scene_photos", "file": rel, "missing": lacks})
    row = {
        "scope": "legacy_scene_photos_unbound", "file": rel, "exists": bool(fp), "sha256": sha,
        "word": e.get("phrase"), "sentence": e.get("sentence"), "sentence_fp": sentence_fp(e.get("sentence", "")),
        "legacy_stage": e.get("stage"), "caption": e.get("caption"), "title": e.get("title"),
        "author": e.get("author"), "license": e.get("license"), "license_url": e.get("licenseUrl"), "source": e.get("source"), "changes": e.get("changes"),
        "p12_scene_id": None, "p12_sense_id": None, "p12_review_status": "LEGACY_UNBOUND_REVIEW_REQUIRED",
        "issues": issues, "usable_as_p12_evidence": False,
    }
    legacy_photo_rows.append(row); inventory.append(row)
    if lacks:
        mismatches.append({"scope": "legacy_scene_photos", "file": rel, "issues": ["license_metadata_missing:" + ",".join(lacks)]})
for h, refs in photo_hashes.items():
    if len(refs) > 1:
        duplicates.append({"scope": "legacy_scene_photos", "sha256": h, "refs": refs})

clips_doc = read_json(ROOT / "app/src/main/assets/clips/clips.json", {})
film = clips_doc.get("film", {})
clips_rows = []
for c in clips_doc.get("clips", []):
    rel = c.get("asset")
    fp = ROOT / "app/src/main/assets" / rel if rel else None
    issues = []
    sha = None
    if not fp or not fp.exists():
        issues.append("file_missing"); missing.append({"scope": "legacy_clips", "clip": c.get("id"), "file": rel, "reason": "file_missing"})
    else:
        sha = sha256_file(fp)
        dec = file_decode_check(fp, "video")
        if dec:
            issues.append("decode:" + ",".join(dec)); corrupted.append({"scope": "legacy_clips", "file": rel, "issues": dec})
    lines = c.get("lines", [])
    for ln in lines:
        inventory.append({
            "scope": "legacy_clips_unbound", "file": rel, "asset_id": c.get("id"), "exists": bool(fp and fp.exists()), "sha256": sha,
            "type": "video", "format": "mp4", "file_size": fp.stat().st_size if fp and fp.exists() else None,
            "language": "en", "sentence": ln.get("en"), "translation": ln.get("zh"), "sentence_fp": sentence_fp(ln.get("en", "")),
            "subtitle_start_ms": ln.get("startMs"), "subtitle_end_ms": ln.get("endMs"),
            "source": film.get("source"), "author": film.get("author"), "license": film.get("license"), "license_basis": film.get("note"),
            "alt_text": c.get("title"), "subtitles": lines, "p12_scene_id": None, "p12_sense_id": None,
            "p12_review_status": "LEGACY_UNBOUND_REVIEW_REQUIRED", "issues": issues, "usable_as_p12_evidence": False,
        })
    clips_rows.append({
        "scope": "legacy_clips_unbound", "clip_id": c.get("id"), "file": rel, "exists": bool(fp and fp.exists()), "sha256": sha,
        "bytes": fp.stat().st_size if fp and fp.exists() else None, "duration_ms": c.get("durationMs"), "lines": len(lines),
        "words": [w.get("w") for w in c.get("words", [])], "film": film, "issues": issues,
        "p12_scene_id": None, "p12_sense_id": None, "p12_review_status": "LEGACY_UNBOUND_REVIEW_REQUIRED",
    })

# 其他 Android raw/drawable 媒体
android_res_media = []
for sub in ("app/src/main/res/raw", "app/src/main/res/drawable", "app/src/main/res/drawable-nodpi"):
    d = ROOT / sub
    if d.exists():
        for fp in sorted(d.iterdir()):
            if fp.is_file() and fp.suffix.lower() in {".mp3", ".wav", ".ogg", ".mp4", ".jpg", ".png", ".webp"}:
                row = {"scope": "android_res_media", "file": str(fp.relative_to(ROOT)), "size": fp.stat().st_size, "sha256": sha256_file(fp),
                       "p12_scene_id": None, "p12_review_status": "LEGACY_UNBOUND_REVIEW_REQUIRED", "source": "", "author": "", "license": "", "license_basis": ""}
                android_res_media.append(row); inventory.append(row)
                unverified.append({"scope": "android_res_media", "file": row["file"], "missing": ["source", "author", "license", "license_basis"]})

# ---------- 3. 词库 / 考点清单 ----------
vocab = read_json(ROOT / "resources/vocabulary/manifest.json", {})
exams = read_json(ROOT / "resources/exams/manifest.json", {})
packs = vocab.get("packs", [])
vocab_rows = []
for p in packs:
    # 统计词包实际词条数（若存在 data 文件）
    data_file = None
    for cand in (p.get("data"), p.get("file"), f"{p.get('id')}.json"):
        if cand:
            for base in (ROOT / "resources/vocabulary", ROOT / "resources/vocabulary" / "packs"):
                if (base / cand).exists():
                    data_file = base / cand; break
        if data_file: break
    words = []
    if data_file:
        d = read_json(data_file, {})
        words = d.get("words", d.get("entries", d if isinstance(d, list) else []))
    vocab_rows.append({
        "pack_id": p.get("id"), "name": p.get("name"), "word_count": p.get("word_count"), "actual_words": len(words),
        "source": p.get("source"), "license": p.get("license"), "verification_status": p.get("verification_status"),
        "data_file": str(data_file.relative_to(ROOT)) if data_file else None,
    })

# ---------- 4. 后端 scene 图片缓存 ----------
cache_dir = BACKEND / "media" / "scene"
audit_dir = cache_dir / "_audit"
cache_files, cache_sidecars, cache_issues = [], [], []
cache_bytes = 0
if cache_dir.exists():
    for fp in sorted(cache_dir.rglob("*")):
        if not fp.is_file():
            continue
        cache_bytes += fp.stat().st_size
        rel = str(fp.relative_to(ROOT))
        if fp.suffix.lower() in {".jpg", ".png", ".webp"}:
            entry = {"file": rel, "size": fp.stat().st_size, "sha256": sha256_file(fp), "decode_issues": file_decode_check(fp, "image")}
            cache_files.append(entry)
            if entry["decode_issues"]:
                corrupted.append({"scope": "media_scene_cache", "file": rel, "issues": entry["decode_issues"]})
        elif fp.suffix.lower() == ".json" and "_audit" not in fp.parts:
            cache_sidecars.append(fp)
audit_index = read_json(audit_dir / "index.json", {})
slots = read_json(audit_dir / "slots.json", {})
for key, idx in (audit_index.items() if isinstance(audit_index, dict) else []):
    sidecar = cache_dir / f"{key}.json"
    media = next((cache_dir / f"{key}.{e}" for e in ("jpg", "png", "webp") if (cache_dir / f"{key}.{e}").exists()), None)
    review_dir = audit_dir / "review"
    review_media = next((m for e in ("jpg", "png", "webp") for m in (sorted(review_dir.glob(f"{key.lstrip('r')}*.{e}")) if review_dir.exists() else [])), None) if review_dir.exists() else None
    status = (idx.get("status") if isinstance(idx, dict) else "unknown") if isinstance(idx, dict) else "unknown"
    if not media and not sidecar.exists() and not review_media:
        cache_issues.append({"key": key, "issue": "index_entry_without_media_or_sidecar", "status": status})
    elif not media and not review_media:
        cache_issues.append({"key": key, "issue": "index_entry_without_media_file", "status": status, "sidecar_exists": sidecar.exists()})
    if review_media and not media:
        # 审核候选图存放在 _audit/review/ 下，只用于复核，不进入学习端
        inventory.append({
            "scope": "backend_scene_cache_review_candidate", "key": key, "file": str(review_media.relative_to(ROOT)),
            "exists": True, "p12_scene_id": None, "p12_sense_id": None, "word": audit_ms.get("word") if isinstance(idx, dict) else None,
            "p12_review_status": f"CACHE_{status}", "license": None, "author": None, "source": None,
            "usable_as_p12_evidence": False, "issues": ["license_metadata_missing_in_auto_review_index"],
        })
    audit_ms = dict(idx) if isinstance(idx, dict) else {}
    if not str(audit_ms.get("license") or "").strip():
        # 从侧车读取许可信息
        sc = read_json(sidecar, {}) if sidecar.exists() else {}
        audit_ms.update({k: sc.get(k) for k in ("license", "author", "source_url", "title", "word", "sense", "audit_status") if sc.get(k) is not None})
    lacks = [] if audit_ms.get("license") and audit_ms.get("source_url") and audit_ms.get("author") else [
        k for k in ("license", "source_url", "author") if not audit_ms.get({ "source_url": "source_url" }.get(k, k))]
    if lacks:
        unverified.append({"scope": "media_scene_cache", "key": key, "missing": lacks})
    inventory.append({
        "scope": "backend_scene_cache_unpublished", "key": key, "file": str(media.relative_to(ROOT)) if media else None,
        "exists": bool(media), "p12_scene_id": None, "p12_sense_id": None,
        "word": audit_ms.get("word"), "sense_id": audit_ms.get("sense"), "legacy_stage": None,
        "p12_review_status": f"CACHE_{status}", "license": audit_ms.get("license"), "author": audit_ms.get("author"),
        "source": audit_ms.get("source_url"), "title": audit_ms.get("title"), "usable_as_p12_evidence": False,
        "issues": [] if media else ["media_missing"],
    })

# 校验 Android 包内示例图与视频是否与 P12 库一致（避免误以为已接入）
p12_photo_sources = set()
for aid, a in assets.items():
    for v in a.get("versions", []):
        if str(v.get("source") or "").startswith("https://commons.wikimedia.org"):
            p12_photo_sources.add(v["source"])

# ---------- 5. 汇总 ----------
p12_published_scenes = [s for s in scene_summary if s["active_version"]]
p12_binds = [r for r in inventory if r["scope"] == "p12_published_binding"]
p12_ok_binds = [r for r in p12_binds if r["binding_state"] == "ok"]
p12_scenes_ok = [s for s in p12_published_scenes if not any(b["state"] != "ok" for b in s["active_bindings"])]
legacy_photos_inv = [r for r in inventory if r["scope"] == "legacy_scene_photos_unbound"]
legacy_clips_inv = [r for r in inventory if r["scope"] == "legacy_clips_unbound"]
legacy_clips_unique = {r["asset_id"] for r in legacy_clips_inv}
# 每场景每阶段句子数
stage_sentence_counts = Counter()
for s in scene_summary:
    for k in ("understand", "recall", "transfer", "review"):
        if k in s["stages"]:
            stage_sentence_counts[k] += 1
# 词头/词义/搭配计数
all_words = set()
all_senses = set()
for s in scene_summary:
    if s.get("word"): all_words.add(s["word"].lower())
    if s.get("sense_id"): all_senses.add(((s.get("word") or "").lower(), s.get("sense_id")))
for r in legacy_photo_rows:
    if r.get("word"): all_words.add(str(r["word"]).lower())
for r in clips_rows:
    for w in r.get("words") or []:
        if w: all_words.add(str(w).lower())
for p in vocab_rows:
    # manifest 提供词包字数，实际 word 列表若存在再算
    pass
# 搭配（clips.words 与 scene word 中的多词短语）
collocations = sorted({w for r in clips_rows for w in (r.get("words") or []) if " " in str(w)})
for s in scene_summary:
    if s.get("word") and " " in s["word"]: collocations.append(s["word"])
collocations = sorted(set(collocations))

cache_total_files = sum(len(list(cache_dir.rglob("*"))) for _ in ([0]) if cache_dir.exists()) if cache_dir.exists() else 0
all_cache_file_paths = [p for p in cache_dir.rglob("*") if p.is_file()] if cache_dir.exists() else []
summary = {
    "generated_at": datetime.now(timezone.utc).astimezone().isoformat(timespec="seconds"),
    "scanned_roots": ["app/src/main/assets/scene_photos", "app/src/main/assets/clips", "app/src/main/res", "resources/vocabulary", "resources/exams", "wordflow-backend/media/scene", "wordflow-backend/p12_data"],
    "counts": {
        "p12_assets_total": len(assets),
        "p12_asset_versions_total": sum(len(a["versions"]) for a in asset_report.values()),
        "p12_assets_approved_current": sum(1 for a in asset_report.values() if a["versions"] and next(v for v in a["versions"] if v["version"] == a["current_version"])["review_status"] == "approved"),
        "p12_scenes_total": len(scenes),
        "p12_scenes_published": len(p12_published_scenes),
        "p12_scenes_published_clean": len(p12_scenes_ok),
        "p12_published_bindings": len(p12_binds),
        "p12_published_bindings_ok": len(p12_ok_binds),
        "p12_published_scene_versions": sorted(s["active_version"] for s in p12_published_scenes),
        "p12_distinct_words": len({s["word"].lower() for s in p12_published_scenes if s.get("word")}),
        "p12_distinct_senses": len({(s["word"].lower(), s["sense_id"]) for s in p12_published_scenes if s.get("word")}),
        "p12_stage_sentence_counts": dict(stage_sentence_counts),
        "p12_published_scene_titles": {s["scene_id"]: s["title"] for s in p12_published_scenes},
        "legacy_scene_photos_entries": len(legacy_photo_rows),
        "legacy_scene_photos_present": sum(1 for r in legacy_photo_rows if r["exists"]),
        "legacy_scene_photos_stage_counts": dict(Counter(str(r.get("legacy_stage")) for r in legacy_photo_rows)),
        "legacy_scene_photos_license_counts": dict(Counter(str(r.get("license")) for r in legacy_photo_rows)),
        "legacy_clips": len(clips_rows),
        "legacy_clip_sentence_rows": len(legacy_clips_inv),
        "legacy_clips_total_bytes": sum((r.get("bytes") or 0) for r in clips_rows),
        "android_res_media_files": len(android_res_media),
        "vocab_manifest_packs": len(packs),
        "vocab_manifest_declared_words": sum(int(p.get("word_count") or 0) for p in packs),
        "vocab_manifest_total_shipped_words": vocab.get("current_shipped_total_words"),
        "vocab_manifest_status": vocab.get("current_shipped_status"),
        "vocab_manifest_target_status": vocab.get("target_status"),
        "vocab_word_rows_with_data_files": sum(1 for r in vocab_rows if r["data_file"]),
        "vocab_actual_words_in_data_files": sum(r["actual_words"] for r in vocab_rows),
        "word_heads_seen": len(all_words),
        "senses_seen": len(all_senses),
        "collocations_seen": len(collocations),
        "backend_scene_cache_files": len(all_cache_file_paths),
        "backend_scene_cache_bytes": cache_bytes,
        "backend_scene_cache_media_files": len(cache_files),
        "backend_scene_cache_audit_index_entries": len(audit_index) if isinstance(audit_index, dict) else 0,
        "backend_scene_cache_slots": len(slots.get("slots", slots)) if isinstance(slots, (dict, list)) else 0,
    },
    "media_availability": {
        "p12_published_images": len({r["asset_id"] for r in p12_binds if r["type"] == "image" and r["binding_state"] == "ok"}),
        "p12_published_audio": len({r["asset_id"] for r in p12_binds if r["type"] == "audio" and r["binding_state"] == "ok"}),
        "p12_published_video": len({r["asset_id"] for r in p12_binds if r["type"] == "video" and r["binding_state"] == "ok"}),
        "legacy_images": sum(1 for r in legacy_photo_rows if r["exists"]),
        "legacy_videos": sum(1 for r in clips_rows if r["exists"]),
        "legacy_audio_in_res": sum(1 for r in android_res_media if Path(r["file"]).suffix.lower() in {".mp3", ".wav", ".ogg"}),
    },
    "issues": {
        "missing_count": len(missing), "mismatches_count": len(mismatches), "corrupted_count": len(corrupted),
        "duplicates_count": len(duplicates), "unverified_authorization_count": len(unverified),
        "cache_issues_count": len(cache_issues),
    },
    "license_summary": {
        "p12_published_asset_licenses": dict(Counter(r["license"] for r in p12_binds)),
        "legacy_scene_photos_licenses": dict(Counter(str(r.get("license")) for r in legacy_photo_rows)),
        "legacy_clip_film_license": film.get("license"),
        "p12_unverified_count": len([u for u in unverified if u["scope"] == "p12_asset"]),
        "legacy_unverified_scene_photos_count": len([u for u in unverified if u["scope"] == "legacy_scene_photos"]),
        "media_scene_cache_unverified_count": len([u for u in unverified if u["scope"] == "media_scene_cache"]),
        "android_res_unverified_count": len([u for u in unverified if u["scope"] == "android_res_media"]),
        "note": "legacy scene_photos/clips 有作者/许可/来源字段，但未绑定到 P12 sceneId/内容版本/义项/句子指纹，也未经过 P12 审核；不得当作 P12 已验证覆盖。",
    },
    "coverage": {
        "published_scene_with_reliable_media_ratio": f"{len(p12_scenes_ok)}/{len(p12_published_scenes)}",
        "published_binding_valid_ratio": f"{len(p12_ok_binds)}/{len(p12_binds)}",
        "legacy_scene_photos_bound_to_p12": "0/%d" % len(legacy_photo_rows),
        "legacy_clips_bound_to_p12": "0/%d" % len(clips_rows),
    },
    "cache_cleanup_behavior": {
        "backend_scene_cache_dir": str(cache_dir.relative_to(ROOT)),
        "quarantine_dir": "wordflow-backend/media/scene/_quarantine（配置存在，当前目录未创建/为空）",
        "observed_cleanup": "当前仓库未发现 media/scene 自动过期清理实现或调用记录；P12 离线缓存清理由学习端手动清空/单条删除/Cache Storage 版本名 wordflow-p12-offline-v1 控制；后端 p12_data 旧文件版本按设计保留用于回滚，不自动清理。",
        "quarantine_exists": (cache_dir / "_quarantine").exists(),
    },
    "notes": [
        "所有计数均由 p12_media_audit.py 在本轮实时扫描当前文件重算，未引用历史统计。",
        "P12 发布清单来自 wordflow-backend/p12_data（隔离验收文件库）；P12-03 的 p12-admin-ui 已下架，不计入已发布覆盖。",
        "没有声学模型接入；P12 不提供声学评分，文字转写仅用于文本评价（本轮未接入转写模型）。",
    ],
}

# 写出文件
(OUT / "media-inventory.json").write_text(json.dumps({
    "schema": 1, "generated_at": summary["generated_at"], "summary": summary,
    "p12_assets": asset_report, "p12_scenes": scene_summary,
    "legacy_scene_photos": legacy_photo_rows, "legacy_clips": clips_rows,
    "android_res_media": android_res_media, "vocab_packs": vocab_rows,
    "backend_scene_cache_media": cache_files, "backend_scene_cache_index": audit_index,
    "items": inventory,
}, ensure_ascii=False, indent=2), encoding="utf-8")

(OUT / "mismatch-missing.json").write_text(json.dumps({
    "generated_at": summary["generated_at"],
    "missing": missing, "mismatches": mismatches, "corrupted": corrupted, "duplicates": duplicates,
    "unverified_authorization": unverified, "cache_issues": cache_issues,
    "summary": summary["issues"],
}, ensure_ascii=False, indent=2), encoding="utf-8")

# 来源与授权表 CSV（UTF-8 BOM，便于 Excel 打开）
buf = io.StringIO(newline="")
w = csv.writer(buf)
w.writerow(["scope", "asset_or_file", "scene_id", "scene_version", "word_or_title", "sense_or_stage", "author", "source", "license", "license_basis", "review_status", "sha256", "bytes", "usable_as_p12_evidence"])
for aid, a in sorted(asset_report.items()):
    for v in a["versions"]:
        w.writerow(["p12_asset", f"{aid}@v{v['version']}", "", "", a.get("title") or "", a.get("type") or "", v.get("author") or "", v.get("source") or "", v.get("license") or "", v.get("license_basis") or "", v.get("review_status") or "", v.get("sha256_disk") or "", v.get("disk_size") or "", "yes"])
for s in scene_summary:
    for b in s["active_bindings"]:
        v = next((x for x in asset_report.get(b["asset_id"], {}).get("versions", []) if x["version"] == b["asset_version"]), {})
        w.writerow(["p12_published_binding", f"{b['asset_id']}@v{b['asset_version']}", s["scene_id"], s["active_version"], s.get("word") or "", f"{b['stage']}/{b['role']}" , v.get("author") or "", v.get("source") or "", v.get("license") or "", v.get("license_basis") or "", v.get("review_status") or "", v.get("sha256_disk") or "", v.get("disk_size") or "", "yes" if b["state"] == "ok" else "no"])
for r in legacy_photo_rows:
    w.writerow(["legacy_scene_photos_unbound", r["file"], "", "", r.get("word") or r.get("title") or "", f"legacy_{r.get('legacy_stage')}", r.get("author") or "", r.get("source") or "", r.get("license") or "", f"{r.get('license_url')}; {r.get('changes')}", r["p12_review_status"], r.get("sha256") or "", next((x["size"] for x in [{"size": (ROOT / "app/src/main/assets/scene_photos" / r["file"]).stat().st_size if (ROOT / "app/src/main/assets/scene_photos" / str(r["file"])).exists() else None}]), ""), "no"])
for r in clips_rows:
    w.writerow(["legacy_clips_unbound", r["file"], "", "", r["clip_id"], "video", film.get("author") or "", film.get("source") or "", film.get("license") or "", film.get("note") or "", r["p12_review_status"], r.get("sha256") or "", r.get("bytes") or "", "no"])
for r in android_res_media:
    w.writerow(["android_res_media", r["file"], "", "", "", "", "", "", "", "", r["p12_review_status"], r.get("sha256") or "", r.get("size") or "", "no"])
for k, idx in (audit_index.items() if isinstance(audit_index, dict) else []):
    sc = read_json(cache_dir / f"{k}.json", {})
    w.writerow(["backend_scene_cache_unpublished", f"media/scene/{k}", "", "", sc.get("title") or idx.get("title") or "", str(sc.get("word") or idx.get("word") or ""), sc.get("author") or "", sc.get("source_url") or "", sc.get("license") or "", "", f"CACHE_{idx.get('status')}", "", "", "no"])
for p in vocab_rows:
    w.writerow(["vocab_manifest", p["pack_id"], "", "", p["name"], str(p["word_count"]), "", p.get("source") or "", p.get("license") or "", p.get("verification_status") or "", p.get("verification_status") or "", "", "", "no"])
(OUT / "source-license-table.csv").write_text("\ufeff" + buf.getvalue(), encoding="utf-8")

(OUT / "audit-summary.json").write_text(json.dumps(summary, ensure_ascii=False, indent=2), encoding="utf-8")

# 控制台摘要
print(json.dumps({"counts": summary["counts"], "issues": summary["issues"], "license": summary["license_summary"], "coverage": summary["coverage"]}, ensure_ascii=False, indent=2))
ok = not (missing or mismatches or corrupted or [d for d in duplicates if not d.get("expected_test_copy")] or cache_issues or [u for u in unverified if u["scope"] == "p12_asset"])
sys.exit(0 if ok else 1)