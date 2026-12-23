"""P12 contextual media store.

File-backed on purpose: P12 is an editorial/media subsystem that does not touch the
existing learner database schema. Every write is atomic, every release is immutable,
and every publish/rollback re-validates the real bytes, review state and license.
"""
from __future__ import annotations

import copy
import hashlib
import io
import json
import os
import re
import threading
import uuid
import wave
from datetime import datetime, timezone
from pathlib import Path
from typing import Any

from PIL import Image

from app.core.config import settings
from app.core.exceptions import AppBusinessError

STAGES = ("understand", "recall", "transfer", "review")
STAGE_LABELS = {"understand": "理解", "recall": "回忆", "transfer": "迁移", "review": "复盘"}
ROLES = ("image", "audio", "video")
ORIGINS = {"existing_licensed", "self_authored_test", "model_generated"}
MAX_FILE = {"image": 8 * 1024 * 1024, "audio": 20 * 1024 * 1024, "video": 50 * 1024 * 1024}
HARD_MAX = max(MAX_FILE.values())
SCENE_ID_RE = re.compile(r"^[a-z0-9][a-z0-9-]{2,63}$")
ASSET_ID_RE = re.compile(r"^[a-z0-9][a-z0-9_-]{2,63}$")
_LOCK = threading.RLock()


class MediaError(Exception):
    def __init__(self, code: str, message: str):
        self.code = code
        self.message = message
        super().__init__(message)


def biz(code: int, message: str, status: int = 422) -> AppBusinessError:
    return AppBusinessError(code, message, status)


def now_iso() -> str:
    return datetime.now(timezone.utc).isoformat(timespec="seconds")


def data_root() -> Path:
    raw = Path(settings.p12_data_dir)
    if not raw.is_absolute():
        raw = Path(__file__).resolve().parents[3] / raw
    root = raw.resolve()
    root.mkdir(parents=True, exist_ok=True)
    return root


def _read(path: Path, default: dict) -> dict:
    if not path.exists():
        return copy.deepcopy(default)
    return json.loads(path.read_text(encoding="utf-8"))


def _write(path: Path, payload: dict) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    tmp = path.with_suffix(path.suffix + ".tmp")
    tmp.write_text(json.dumps(payload, ensure_ascii=False, indent=2), encoding="utf-8")
    os.replace(tmp, path)


def _library() -> dict:
    lib = _read(data_root() / "library.json", {"schema_version": 1, "assets": {}, "audit": []})
    lib.setdefault("assets", {})
    lib.setdefault("audit", [])
    return lib


def _scenes() -> dict:
    data = _read(data_root() / "scenes.json", {"schema_version": 1, "scenes": {}})
    data.setdefault("scenes", {})
    return data


def _practice() -> dict:
    data = _read(data_root() / "practice.json", {"schema_version": 1, "records": []})
    data.setdefault("records", [])
    return data


def _audit(container: dict, actor: str, action: str, **extra: Any) -> None:
    item = {"at": now_iso(), "actor": str(actor), "action": action}
    item.update(extra)
    container.setdefault("audit", []).append(item)
    if len(container["audit"]) > 5000:
        container["audit"] = container["audit"][-5000:]


def sentence_fp(sentence: str) -> str:
    norm = " ".join(str(sentence or "").strip().lower().split())
    return hashlib.sha256(norm.encode("utf-8")).hexdigest()[:16]


def norm_answer(value: str) -> str:
    text = str(value or "").strip().lower()
    text = re.sub(r"[^\w\u4e00-\u9fff]+", " ", text)
    return " ".join(text.split())


# ------------------------------------------------------------------ bytes validation
def validate_media_bytes(content: bytes, declared: str | None = None) -> dict:
    """Inspect real file content; never trust the filename or Content-Type."""
    if not content:
        raise MediaError("empty_file", "文件为空。")
    if len(content) > HARD_MAX:
        raise MediaError("file_too_large", "文件超过 50MB 上限。")
    kind = ""
    detail: dict[str, Any] = {}
    # image: decode with Pillow (rejects HTML/SVG renamed to .jpg)
    try:
        with Image.open(io.BytesIO(content)) as im:
            im.verify()
        with Image.open(io.BytesIO(content)) as im:
            fmt = (im.format or "").upper()
            if fmt not in {"JPEG", "PNG", "WEBP"}:
                raise MediaError("unsupported_image", f"不支持的图片格式：{fmt or '未知'}。")
            w, h = im.size
            if not (16 <= w <= 8192 and 16 <= h <= 8192):
                raise MediaError("image_dimensions", "图片尺寸超出 16–8192 像素范围。")
        kind, mime, ext = "image", {"JPEG": "image/jpeg", "PNG": "image/png", "WEBP": "image/webp"}[fmt], {"JPEG": "jpg", "PNG": "png", "WEBP": "webp"}[fmt]
        detail = {"width": w, "height": h, "format": fmt.lower(), "mime": mime, "ext": ext}
    except MediaError:
        raise
    except Exception:
        pass
    # audio: WAV / MP3 / OGG
    if not kind and len(content) >= 44 and content[:4] == b"RIFF" and content[8:12] == b"WAVE":
        try:
            with wave.open(io.BytesIO(content), "rb") as wf:
                channels, rate, frames = wf.getnchannels(), wf.getframerate(), wf.getnframes()
                if frames <= 0 or not (8000 <= rate <= 192000) or not (1 <= channels <= 8):
                    raise MediaError("invalid_audio", "WAV 音频头无效或为空。")
                duration_ms = int(round(frames * 1000 / rate))
                if not (50 <= duration_ms <= 3_600_000):
                    raise MediaError("invalid_audio_duration", "音频时长不在 50ms–60min 范围内。")
            kind, detail = "audio", {"format": "wav", "mime": "audio/wav", "ext": "wav", "duration_ms": duration_ms}
        except MediaError:
            raise
        except Exception as exc:
            raise MediaError("invalid_audio", f"WAV 文件损坏：{exc}") from exc
    elif not kind and (content[:3] == b"ID3" or content[:2] in (b"\xff\xfb", b"\xff\xf3", b"\xff\xf2")):
        kind, detail = "audio", {"format": "mp3", "mime": "audio/mpeg", "ext": "mp3"}
    elif not kind and content[:4] == b"OggS":
        kind, detail = "audio", {"format": "ogg", "mime": "audio/ogg", "ext": "ogg"}
    # video: MP4 / WebM (container header only; no decoder is available locally)
    elif not kind and len(content) >= 12 and content[4:8] == b"ftyp":
        kind, detail = "video", {"format": "mp4", "mime": "video/mp4", "ext": "mp4"}
    elif not kind and len(content) >= 4 and content[:4] == b"\x1aE\xdf\xa3":
        kind, detail = "video", {"format": "webm", "mime": "video/webm", "ext": "webm"}
    if not kind:
        raise MediaError("unrecognized_type", "无法识别真实文件类型（仅接受 JPG/PNG/WEBP、WAV/MP3/OGG、MP4/WEBM）。")
    if len(content) > MAX_FILE[kind]:
        raise MediaError("file_too_large", f"{kind} 文件超过该类型上限 {MAX_FILE[kind] // (1024 * 1024)}MB。")
    if kind == "video" and len(content) < 512:
        raise MediaError("invalid_video", "视频容器过小，疑似损坏。")
    if kind == "audio" and len(content) < 64:
        raise MediaError("invalid_audio", "音频文件过小，疑似损坏。")
    if declared and declared != kind:
        raise MediaError("type_mismatch", f"声明的类型（{declared}）与真实内容（{kind}）不一致。")
    detail["type"] = kind
    return detail


def _clean_subtitles(value: Any) -> list[dict]:
    if value in (None, "", []):
        return []
    if isinstance(value, str):
        try:
            value = json.loads(value)
        except Exception as exc:
            raise MediaError("invalid_subtitles", "字幕必须是 JSON 数组。") from exc
    if not isinstance(value, list) or len(value) > 500:
        raise MediaError("invalid_subtitles", "字幕必须是最多 500 条的数组。")
    clean = []
    for item in value:
        if not isinstance(item, dict):
            raise MediaError("invalid_subtitles", "字幕条目必须是对象。")
        try:
            start, end = int(item.get("start_ms", 0)), int(item.get("end_ms", 0))
        except Exception as exc:
            raise MediaError("invalid_subtitles", "字幕时间必须是毫秒整数。") from exc
        text = str(item.get("text", "")).strip()[:300]
        if start < 0 or end <= start or not text:
            raise MediaError("invalid_subtitles", "字幕需要满足 0 ≤ start_ms < end_ms 且 text 非空。")
        clean.append({"start_ms": start, "end_ms": end, "text": text})
    clean.sort(key=lambda x: x["start_ms"])
    return clean


def _clean_crop(value: Any) -> dict:
    if value in (None, ""):
        return {}
    if isinstance(value, str):
        try:
            value = json.loads(value)
        except Exception as exc:
            raise MediaError("invalid_crop", "裁切预览必须是 JSON 对象。") from exc
    if not isinstance(value, dict):
        raise MediaError("invalid_crop", "裁切预览必须是对象。")
    out = {}
    for key, lo, hi in (("x", 0, 100), ("y", 0, 100), ("zoom", 1, 3)):
        if key in value and value[key] is not None:
            try:
                num = float(value[key])
            except Exception as exc:
                raise MediaError("invalid_crop", "裁切预览参数必须是数字。") from exc
            if not (lo <= num <= hi):
                raise MediaError("invalid_crop", "裁切参数超出范围。")
            out[key] = round(num, 2)
    if "aspect" in value and value["aspect"] is not None:
        aspect = str(value["aspect"])
        if aspect not in {"1:1", "4:3", "16:9", "3:4"}:
            raise MediaError("invalid_crop", "裁切宽高比仅支持 1:1 / 4:3 / 16:9 / 3:4。")
        out["aspect"] = aspect
    return out


def _sha(content: bytes) -> str:
    return hashlib.sha256(content).hexdigest()


def _file_path(asset_id: str, version: dict) -> Path:
    return data_root() / "files" / asset_id / f"v{int(version['version'])}.{version['ext']}"


def _version_issues(asset: dict, version: dict, require_metadata: bool = True) -> list[dict]:
    issues: list[dict] = []
    aid, ver = asset["asset_id"], int(version["version"])
    if asset.get("license_revoked"):
        issues.append({"code": "license_revoked", "asset_id": aid, "asset_version": ver, "message": "该媒体许可已撤销。"})
    if asset.get("withdrawn"):
        issues.append({"code": "asset_withdrawn", "asset_id": aid, "asset_version": ver, "message": "该媒体已下架。"})
    if version.get("review_status") != "approved":
        issues.append({"code": "asset_not_approved", "asset_id": aid, "asset_version": ver, "message": f"媒体版本未通过审核（当前：{version.get('review_status')}）。"})
    if require_metadata:
        for key, label in (("source", "来源"), ("author", "作者"), ("license", "许可证"), ("license_basis", "授权依据")):
            if not str(version.get(key) or "").strip():
                issues.append({"code": f"missing_{key}", "asset_id": aid, "asset_version": ver, "message": f"缺少{label}信息。"})
        if version.get("origin") not in ORIGINS:
            issues.append({"code": "invalid_origin", "asset_id": aid, "asset_version": ver, "message": "内容来源类型无效。"})
        if version.get("origin") == "model_generated" and "generat" not in str(version.get("license_basis") or "").lower() and "模型" not in str(version.get("license_basis") or ""):
            issues.append({"code": "missing_generation_license_note", "asset_id": aid, "asset_version": ver, "message": "AI 生成媒体必须在授权依据中说明生成模型与使用范围。"})
        if asset.get("type") == "image" and not str(version.get("alt_text") or "").strip():
            issues.append({"code": "missing_alt_text", "asset_id": aid, "asset_version": ver, "message": "图片缺少替代文本。"})
    path = _file_path(aid, version)
    if not path.exists():
        issues.append({"code": "file_missing", "asset_id": aid, "asset_version": ver, "message": "媒体文件不存在。"})
    else:
        try:
            content = path.read_bytes()
            if _sha(content) != version.get("sha256"):
                issues.append({"code": "checksum_mismatch", "asset_id": aid, "asset_version": ver, "message": "文件校验值与登记不一致，疑似损坏或被替换。"})
            else:
                detail = validate_media_bytes(content)
                if detail["type"] != asset.get("type") or detail["mime"] != version.get("mime"):
                    issues.append({"code": "file_type_changed", "asset_id": aid, "asset_version": ver, "message": "文件真实类型与登记不一致。"})
        except MediaError as exc:
            issues.append({"code": f"corrupt_file:{exc.code}", "asset_id": aid, "asset_version": ver, "message": exc.message})
    return issues


# ------------------------------------------------------------------ asset API
def _public_version(asset: dict, version: dict, admin: bool = True) -> dict:
    base = {
        "asset_id": asset["asset_id"], "type": asset["type"], "version": int(version["version"]),
        "title": asset.get("title", ""), "mime": version.get("mime"), "format": version.get("format"),
        "size": version.get("size"), "sha256": version.get("sha256"), "width": version.get("width"),
        "height": version.get("height"), "duration_ms": version.get("duration_ms"), "language": version.get("language"),
        "alt_text": version.get("alt_text"), "subtitles": version.get("subtitles") or [],
        "crop_preview": version.get("crop_preview") or {}, "origin": version.get("origin"),
        "offline_ok": bool(version.get("offline_ok", True)), "review_status": version.get("review_status"),
        "reviewed_by": version.get("reviewed_by"), "reviewed_at": version.get("reviewed_at"),
        "review_note": version.get("review_note", ""), "created_at": version.get("created_at"),
        "license_revoked": bool(asset.get("license_revoked")), "license_revoked_reason": asset.get("license_revoked_reason", ""),
        "withdrawn": bool(asset.get("withdrawn")), "is_test_asset": version.get("origin") == "self_authored_test",
        "offline_key": f"p12:{asset['asset_id']}@{int(version['version'])}",
        "file_available": _file_path(asset["asset_id"], version).exists(),
        "issues": _version_issues(asset, version, require_metadata=False),
    }
    if admin:
        base.update({
            "source": version.get("source"), "author": version.get("author"), "license": version.get("license"),
            "license_basis": version.get("license_basis"), "attribution": version.get("attribution"),
            "original_name": version.get("original_name"), "created_by": version.get("created_by"),
            "url": f"/api/v1/p12/assets/{asset['asset_id']}/versions/{int(version['version'])}/file",
        })
    return base


def _admin_asset(asset: dict) -> dict:
    current = next((v for v in asset["versions"] if int(v["version"]) == int(asset["current_version"])), asset["versions"][-1])
    return {
        "asset_id": asset["asset_id"], "type": asset["type"], "title": asset.get("title", ""),
        "status": asset.get("status"), "current_version": int(asset["current_version"]),
        "license_revoked": bool(asset.get("license_revoked")), "license_revoked_reason": asset.get("license_revoked_reason", ""),
        "withdrawn": bool(asset.get("withdrawn")), "withdrawn_reason": asset.get("withdrawn_reason", ""),
        "created_at": asset.get("created_at"), "updated_at": asset.get("updated_at"),
        "current": _public_version(asset, current),
        "versions": [_public_version(asset, v) for v in asset["versions"]],
        "approval_issues": _version_issues(asset, current, require_metadata=True),
    }


def list_admin_assets() -> dict:
    with _LOCK:
        lib = _library()
        rows = [_admin_asset(a) for a in lib["assets"].values()]
    rows.sort(key=lambda x: x.get("created_at") or "", reverse=True)
    return {"items": rows, "total": len(rows)}


def get_admin_asset(asset_id: str) -> dict:
    with _LOCK:
        lib = _library()
        asset = lib["assets"].get(asset_id)
        if not asset:
            raise biz(40410, "资源不存在。", 404)
        out = _admin_asset(asset)
        out["audit"] = [a for a in lib["audit"] if a.get("asset_id") == asset_id][-100:]
        return out


def add_asset(content: bytes, filename: str, meta: dict, actor: str, asset_id: str | None = None) -> dict:
    try:
        detail = validate_media_bytes(content, meta.get("declared_type") or None)
    except MediaError as exc:
        raise biz(42210, exc.message, 422) from exc
    title = str(meta.get("title") or "").strip()
    if not title or len(title) > 160:
        raise biz(42211, "请填写 1–160 字的资源标题。", 422)
    origin = str(meta.get("origin") or "").strip()
    if origin not in ORIGINS:
        raise biz(42212, "内容来源必须是 existing_licensed / self_authored_test / model_generated 之一。", 422)
    if asset_id is not None and not ASSET_ID_RE.fullmatch(asset_id):
        raise biz(42213, "资源 ID 仅允许小写字母、数字、连字符和下划线（3–64 字符）。", 422)
    with _LOCK:
        lib = _library()
        aid = asset_id or ("a-" + uuid.uuid4().hex[:10])
        if aid in lib["assets"]:
            raise biz(40910, "资源 ID 已存在，如需更新请使用替换版本。", 409)
        try:
            subtitles = _clean_subtitles(meta.get("subtitles"))
            crop = _clean_crop(meta.get("crop_preview"))
        except MediaError as exc:
            raise biz(42214, exc.message, 422) from exc
        duration = meta.get("duration_ms")
        if duration is None and detail["type"] == "audio":
            duration = detail.get("duration_ms")
        if detail["type"] == "video" and duration is None:
            duration = None
        now = now_iso()
        version = {
            "version": 1, "ext": detail["ext"], "mime": detail["mime"], "format": detail["format"], "size": len(content),
            "sha256": _sha(content), "original_name": Path(str(filename or "upload")).name[:180],
            "width": detail.get("width"), "height": detail.get("height"),
            "duration_ms": int(duration) if duration is not None else None,
            "language": str(meta.get("language") or "en")[:16],
            "alt_text": str(meta.get("alt_text") or "").strip()[:300],
            "source": str(meta.get("source") or "").strip()[:500], "author": str(meta.get("author") or "").strip()[:200],
            "license": str(meta.get("license") or "").strip()[:120], "license_basis": str(meta.get("license_basis") or "").strip()[:500],
            "attribution": str(meta.get("attribution") or "").strip()[:500], "origin": origin,
            "subtitles": subtitles, "crop_preview": crop, "offline_ok": bool(meta.get("offline_ok", True)),
            "review_status": "pending", "reviewed_by": None, "reviewed_at": None, "review_note": "",
            "created_at": now, "created_by": str(actor),
        }
        asset = {
            "asset_id": aid, "type": detail["type"], "title": title, "status": "draft", "current_version": 1,
            "license_revoked": False, "license_revoked_reason": "", "withdrawn": False, "withdrawn_reason": "",
            "versions": [version], "created_at": now, "created_by": str(actor), "updated_at": now,
        }
        path = _file_path(aid, version)
        path.parent.mkdir(parents=True, exist_ok=True)
        tmp = path.with_suffix(path.suffix + ".tmp")
        tmp.write_bytes(content)
        os.replace(tmp, path)
        lib["assets"][aid] = asset
        _audit(lib, actor, "asset_upload", asset_id=aid, version=1, type=detail["type"], sha256=version["sha256"], origin=origin)
        _write(data_root() / "library.json", lib)
        return _admin_asset(asset)


def _find(lib: dict, asset_id: str, version: int | None = None) -> tuple[dict, dict]:
    asset = lib["assets"].get(asset_id)
    if not asset:
        raise biz(40410, "资源不存在。", 404)
    if version is None:
        version = int(asset["current_version"])
    ver = next((v for v in asset["versions"] if int(v["version"]) == int(version)), None)
    if not ver:
        raise biz(40411, "资源版本不存在。", 404)
    return asset, ver


def replace_asset(asset_id: str, content: bytes, filename: str, meta: dict, actor: str) -> dict:
    try:
        detail = validate_media_bytes(content, meta.get("declared_type") or None)
    except MediaError as exc:
        raise biz(42210, exc.message, 422) from exc
    with _LOCK:
        lib = _library()
        asset, old = _find(lib, asset_id)
        if detail["type"] != asset["type"]:
            raise biz(42215, "替换文件必须与原资源类型一致。", 422)
        new_no = max(int(v["version"]) for v in asset["versions"]) + 1
        merged = {k: old.get(k) for k in ("alt_text", "language", "source", "author", "license", "license_basis", "attribution", "origin", "subtitles", "crop_preview", "offline_ok", "duration_ms")}
        for key in list(merged):
            if meta.get(key) is not None:
                merged[key] = meta[key]
        try:
            subtitles = _clean_subtitles(merged.get("subtitles"))
            crop = _clean_crop(merged.get("crop_preview"))
        except MediaError as exc:
            raise biz(42214, exc.message, 422) from exc
        title = str(meta.get("title") or asset.get("title") or "").strip()
        if title:
            asset["title"] = title[:160]
        duration = merged.get("duration_ms")
        if detail["type"] == "audio" and meta.get("duration_ms") is None:
            duration = detail.get("duration_ms")
        now = now_iso()
        version = {
            "version": new_no, "ext": detail["ext"], "mime": detail["mime"], "format": detail["format"], "size": len(content),
            "sha256": _sha(content), "original_name": Path(str(filename or "upload")).name[:180],
            "width": detail.get("width"), "height": detail.get("height"),
            "duration_ms": int(duration) if duration is not None else None,
            "language": str(merged.get("language") or "en")[:16], "alt_text": str(merged.get("alt_text") or "").strip()[:300],
            "source": str(merged.get("source") or "").strip()[:500], "author": str(merged.get("author") or "").strip()[:200],
            "license": str(merged.get("license") or "").strip()[:120], "license_basis": str(merged.get("license_basis") or "").strip()[:500],
            "attribution": str(merged.get("attribution") or "").strip()[:500], "origin": str(merged.get("origin") or "existing_licensed"),
            "subtitles": subtitles, "crop_preview": crop, "offline_ok": bool(merged.get("offline_ok", True)),
            "review_status": "pending", "reviewed_by": None, "reviewed_at": None, "review_note": "",
            "created_at": now, "created_by": str(actor),
        }
        path = _file_path(asset_id, version)
        path.parent.mkdir(parents=True, exist_ok=True)
        tmp = path.with_suffix(path.suffix + ".tmp")
        tmp.write_bytes(content)
        os.replace(tmp, path)
        asset["versions"].append(version)
        asset["current_version"] = new_no
        asset["status"] = "in_review"
        asset["updated_at"] = now
        _audit(lib, actor, "asset_replace", asset_id=asset_id, version=new_no, sha256=version["sha256"])
        _write(data_root() / "library.json", lib)
        return _admin_asset(asset)


def update_version_meta(asset_id: str, version_no: int, patch: dict, actor: str) -> dict:
    with _LOCK:
        lib = _library()
        asset, ver = _find(lib, asset_id, version_no)
        allowed = {"alt_text", "source", "author", "license", "license_basis", "attribution", "origin", "language", "subtitles", "crop_preview", "offline_ok"}
        real_patch = {k: v for k, v in patch.items() if k in allowed}
        if "title" in patch and str(patch["title"]).strip():
            asset["title"] = str(patch["title"]).strip()[:160]
        if "origin" in real_patch and real_patch["origin"] not in ORIGINS:
            raise biz(42212, "内容来源类型无效。", 422)
        try:
            if "subtitles" in real_patch:
                ver["subtitles"] = _clean_subtitles(real_patch.pop("subtitles"))
            if "crop_preview" in real_patch:
                ver["crop_preview"] = _clean_crop(real_patch.pop("crop_preview"))
        except MediaError as exc:
            raise biz(42214, exc.message, 422) from exc
        for key, value in real_patch.items():
            if key == "offline_ok":
                ver[key] = bool(value)
            elif key == "language":
                ver[key] = str(value or "en")[:16]
            else:
                ver[key] = str(value or "").strip()[:500]
        if ver.get("review_status") == "approved":
            ver["review_status"] = "pending"
            ver["review_note"] = "元数据已修改，需要重新审核。"
            asset["status"] = "in_review"
        asset["updated_at"] = now_iso()
        _audit(lib, actor, "asset_metadata_update", asset_id=asset_id, version=int(version_no), fields=sorted(real_patch))
        _write(data_root() / "library.json", lib)
        return _admin_asset(asset)


def review_version(asset_id: str, version_no: int, decision: str, note: str, actor: str) -> dict:
    if decision not in {"approve", "reject"}:
        raise biz(42216, "审核结论只能是 approve 或 reject。", 422)
    with _LOCK:
        lib = _library()
        asset, ver = _find(lib, asset_id, version_no)
        if decision == "approve":
            issues = _version_issues(asset, ver, require_metadata=True)
            # review_status itself is pending at this point; ignore that single issue for the gate
            blocking = [i for i in issues if i["code"] != "asset_not_approved"]
            if blocking:
                text = "；".join(f"{i['code']}: {i['message']}" for i in blocking[:6])
                _audit(lib, actor, "asset_review_blocked", asset_id=asset_id, version=int(version_no), issues=blocking)
                _write(data_root() / "library.json", lib)
                raise biz(42217, f"资源不能通过审核：{text}", 422)
            ver["review_status"] = "approved"
            asset["status"] = "approved"
        else:
            ver["review_status"] = "rejected"
            asset["status"] = "rejected"
        ver["reviewed_by"] = str(actor)
        ver["reviewed_at"] = now_iso()
        ver["review_note"] = str(note or "").strip()[:500]
        asset["updated_at"] = now_iso()
        _audit(lib, actor, "asset_" + decision, asset_id=asset_id, version=int(version_no), note=ver["review_note"])
        _write(data_root() / "library.json", lib)
        return _admin_asset(asset)


def revoke_license(asset_id: str, reason: str, actor: str) -> dict:
    reason = str(reason or "").strip()
    if not reason:
        raise biz(42218, "请填写撤销许可的原因。", 422)
    with _LOCK:
        lib = _library()
        asset, _ = _find(lib, asset_id)
        asset["license_revoked"] = True
        asset["license_revoked_reason"] = reason[:500]
        asset["status"] = "license_revoked"
        asset["updated_at"] = now_iso()
        _audit(lib, actor, "asset_license_revoke", asset_id=asset_id, reason=reason[:500])
        _write(data_root() / "library.json", lib)
        return _admin_asset(asset)


def withdraw_asset(asset_id: str, reason: str, actor: str) -> dict:
    reason = str(reason or "").strip()
    if not reason:
        raise biz(42219, "请填写下架原因。", 422)
    with _LOCK:
        lib = _library()
        asset, _ = _find(lib, asset_id)
        asset["withdrawn"] = True
        asset["withdrawn_reason"] = reason[:500]
        asset["status"] = "withdrawn"
        asset["updated_at"] = now_iso()
        _audit(lib, actor, "asset_withdraw", asset_id=asset_id, reason=reason[:500])
        _write(data_root() / "library.json", lib)
        return _admin_asset(asset)


def get_asset_file(asset_id: str, version_no: int, user: Any) -> tuple[bytes, str, str, str]:
    with _LOCK:
        lib = _library()
        asset, ver = _find(lib, asset_id, version_no)
        is_staff = getattr(user, "role", "") in {"content_editor", "reviewer", "admin"}
        if asset.get("license_revoked"):
            raise biz(40991, "该媒体许可已撤销，已停止提供。", 409)
        if asset.get("withdrawn"):
            raise biz(40992, "该媒体已下架，已停止提供。", 409)
        if not is_staff:
            if ver.get("review_status") != "approved":
                raise biz(40310, "该媒体版本尚未通过审核。", 403)
            scenes = _scenes()
            bound = any(
                sc.get("active_version") is not None and any(
                    b.get("asset_id") == asset_id and int(b.get("asset_version") or 0) == int(version_no)
                    for rel in sc.get("releases", []) if int(rel["version"]) == int(sc["active_version"])
                    for b in rel.get("snapshot", {}).get("bindings", [])
                ) for sc in scenes["scenes"].values()
            )
            if not bound:
                raise biz(40311, "该资源未绑定到任何已发布场景。", 403)
        path = _file_path(asset_id, ver)
        if not path.exists():
            raise biz(40993, "资源文件不存在。", 409)
        content = path.read_bytes()
        if _sha(content) != ver.get("sha256"):
            raise biz(40994, "资源文件校验失败，已阻止展示/播放。", 409)
        try:
            validate_media_bytes(content)
        except MediaError as exc:
            raise biz(40995, f"资源文件损坏：{exc.message}", 409) from exc
        return content, ver["mime"], ver["sha256"], ver.get("original_name") or f"{asset_id}.{ver.get('ext')}"


# ------------------------------------------------------------------ scene helpers
def _normalize_stage(stage: str, raw: dict) -> dict:
    if not isinstance(raw, dict):
        raise biz(42220, f"阶段 {stage} 的内容格式无效。", 422)
    sentence = " ".join(str(raw.get("sentence") or "").split())
    translation = " ".join(str(raw.get("translation") or "").split())
    answer = str(raw.get("answer") or "").strip()
    prompt = str(raw.get("prompt") or "").strip()
    if not sentence or len(sentence) > 500:
        raise biz(42221, f"阶段「{STAGE_LABELS[stage]}」需要 1–500 字符的例句。", 422)
    if not translation or len(translation) > 500:
        raise biz(42222, f"阶段「{STAGE_LABELS[stage]}」需要中文释义/翻译。", 422)
    if not answer or len(answer) > 160:
        raise biz(42223, f"阶段「{STAGE_LABELS[stage]}」需要标准答案。", 422)
    if not prompt or len(prompt) > 300:
        raise biz(42224, f"阶段「{STAGE_LABELS[stage]}」需要题干提示。", 422)
    accepted = [answer]
    for item in raw.get("accepted_answers") or []:
        text = str(item or "").strip()
        if text and text not in accepted:
            accepted.append(text[:160])
    mask = str(raw.get("mask") or "").strip()[:160] or (answer if answer.lower() in sentence.lower() else "")
    hint = str(raw.get("hint") or "").strip()[:300]
    return {"sentence": sentence, "translation": translation, "answer": answer, "accepted_answers": accepted[:12],
            "prompt": prompt, "hint": hint, "mask": mask, "sentence_fp": sentence_fp(sentence)}


def _normalize_stages(raw: dict) -> dict:
    if not isinstance(raw, dict):
        raise biz(42225, "stages 必须是包含四个阶段的 JSON 对象。", 422)
    missing = [s for s in STAGES if s not in raw]
    if missing:
        raise biz(42226, "缺少阶段：" + "、".join(STAGE_LABELS[s] for s in missing), 422)
    extra = [s for s in raw if s not in STAGES]
    if extra:
        raise biz(42227, "包含未知阶段：" + "、".join(map(str, extra)), 422)
    return {s: _normalize_stage(s, raw[s]) for s in STAGES}


def _masked(stage: dict, word: str = "") -> str:
    """Always mask something answer-bearing before the learner answers."""
    sentence = stage["sentence"]
    for mask in (stage.get("mask"), stage.get("answer"), word):
        if not mask:
            continue
        pattern = re.compile(re.escape(str(mask)), re.IGNORECASE)
        replaced, n = pattern.subn("____", sentence, count=1)
        if n:
            return replaced
    tokens = re.findall(r"[A-Za-z][A-Za-z'-]+", sentence)
    if tokens:
        target = tokens[-1]
        return re.sub(r"\b" + re.escape(target) + r"\b", "____", sentence, count=1)
    return "____"


def _snapshot(scene: dict) -> dict:
    return copy.deepcopy({
        "title": scene["title"], "word": scene["word"], "sense_id": scene["sense_id"], "meaning_zh": scene["meaning_zh"],
        "stages": scene["stages"], "bindings": scene["bindings"],
    })


def _binding_state(binding: dict, snapshot_or_scene: dict, lib: dict) -> dict:
    stage = binding.get("stage")
    stage_data = (snapshot_or_scene.get("stages") or {}).get(stage) or {}
    fp = stage_data.get("sentence_fp") or sentence_fp(stage_data.get("sentence", ""))
    asset = lib["assets"].get(binding.get("asset_id"))
    ver = next((v for v in (asset or {}).get("versions", []) if int(v["version"]) == int(binding.get("asset_version") or 0)), None)
    if not asset or not ver:
        return {"state": "missing", "message": "绑定的资源或版本不存在。"}
    if asset.get("license_revoked"):
        return {"state": "license_revoked", "message": "媒体许可已撤销。"}
    if asset.get("withdrawn"):
        return {"state": "asset_withdrawn", "message": "媒体已下架。"}
    if ver.get("review_status") != "approved":
        return {"state": "not_approved", "message": "媒体版本未通过审核。"}
    if asset.get("type") != binding.get("role"):
        return {"state": "role_mismatch", "message": "绑定角色与媒体类型不一致。"}
    if binding.get("sentence_fp") != fp:
        return {"state": "sentence_changed", "message": "例句已修改，媒体需要重新审核绑定。"}
    path = _file_path(asset["asset_id"], ver)
    if not path.exists():
        return {"state": "file_missing", "message": "媒体文件缺失。"}
    if _sha(path.read_bytes()) != ver.get("sha256"):
        return {"state": "checksum_mismatch", "message": "媒体文件校验失败。"}
    return {"state": "ok", "message": ""}


def _snapshot_issues(snapshot: dict, lib: dict) -> list[dict]:
    issues: list[dict] = []
    for key in ("title", "word", "sense_id", "meaning_zh"):
        if not str(snapshot.get(key) or "").strip():
            issues.append({"code": "missing_scene_field", "field": key, "message": f"场景缺少 {key}。"})
    stages = snapshot.get("stages") or {}
    for stage in STAGES:
        st = stages.get(stage)
        if not st:
            issues.append({"code": "missing_stage", "stage": stage, "message": f"缺少阶段：{STAGE_LABELS[stage]}。"})
            continue
        for key in ("sentence", "translation", "answer", "prompt"):
            if not str(st.get(key) or "").strip():
                issues.append({"code": f"missing_stage_{key}", "stage": stage, "message": f"阶段「{STAGE_LABELS[stage]}」缺少 {key}。"})
    seen_orders: dict[tuple, set] = {}
    for binding in snapshot.get("bindings") or []:
        bid = binding.get("binding_id")
        stage = binding.get("stage")
        if stage not in STAGES:
            issues.append({"code": "invalid_stage", "binding_id": bid, "message": "绑定了未知阶段。"})
            continue
        st = stages.get(stage) or {}
        fp = st.get("sentence_fp") or sentence_fp(st.get("sentence", ""))
        if binding.get("sentence_fp") != fp:
            issues.append({"code": "sentence_changed_re_review_required", "stage": stage, "binding_id": bid,
                           "asset_id": binding.get("asset_id"), "message": f"阶段「{STAGE_LABELS[stage]}」例句已变更，绑定媒体需要复审。"})
        aid, vno = binding.get("asset_id"), int(binding.get("asset_version") or 0)
        asset = lib["assets"].get(aid)
        if not asset:
            issues.append({"code": "asset_missing", "stage": stage, "binding_id": bid, "asset_id": aid, "message": "绑定的媒体不存在。"})
            continue
        ver = next((v for v in asset["versions"] if int(v["version"]) == vno), None)
        if not ver:
            issues.append({"code": "asset_version_missing", "stage": stage, "binding_id": bid, "asset_id": aid, "message": "绑定的媒体版本不存在。"})
            continue
        if binding.get("role") != asset.get("type"):
            issues.append({"code": "role_mismatch", "stage": stage, "binding_id": bid, "asset_id": aid, "message": "绑定角色与媒体类型不一致。"})
        issues.extend({**i, "stage": stage, "binding_id": bid} for i in _version_issues(asset, ver, require_metadata=True))
        if binding.get("role") == "video":
            start = binding.get("start_ms")
            end = binding.get("end_ms")
            if start is None or end is None or int(start) < 0 or int(end) <= int(start):
                issues.append({"code": "invalid_video_timing", "stage": stage, "binding_id": bid, "message": "视频绑定需要有效的片段起止时间。"})
            elif ver.get("duration_ms") and int(end) > int(ver["duration_ms"]):
                issues.append({"code": "video_timing_out_of_range", "stage": stage, "binding_id": bid, "message": "视频片段超出视频时长。"})
        order_key = (stage, binding.get("role"), binding.get("order", 0))
        if order_key in seen_orders.setdefault(stage, set()):
            issues.append({"code": "duplicate_order", "stage": stage, "binding_id": bid, "message": "同一阶段同一角色的排序号重复。"})
        seen_orders[stage].add(order_key)
    return issues


def _admin_scene(scene: dict, lib: dict) -> dict:
    out = copy.deepcopy(scene)
    for binding in out["bindings"]:
        binding["_state"] = _binding_state(binding, scene, lib)
    out["publish_checks"] = _snapshot_issues(_snapshot(scene), lib)
    out["active_release"] = next((r for r in scene["releases"] if scene.get("active_version") is not None and int(r["version"]) == int(scene["active_version"])), None)
    out["stage_fps"] = {s: scene["stages"][s].get("sentence_fp") or sentence_fp(scene["stages"][s]["sentence"]) for s in STAGES}
    return out


def _scene_base(scene: dict) -> dict:
    return {k: scene[k] for k in ("id", "title", "word", "sense_id", "meaning_zh", "status", "revision", "active_version", "created_by", "updated_at")}


def list_admin_scenes() -> dict:
    with _LOCK:
        scenes = _scenes()
        lib = _library()
        items = [_admin_scene(s, lib) for s in scenes["scenes"].values()]
    items.sort(key=lambda x: x.get("updated_at") or "", reverse=True)
    return {"items": items, "total": len(items)}


def get_admin_scene(scene_id: str) -> dict:
    with _LOCK:
        scenes = _scenes()
        lib = _library()
        scene = scenes["scenes"].get(scene_id)
        if not scene:
            raise biz(40420, "场景不存在。", 404)
        out = _admin_scene(scene, lib)
        out["audit"] = [a for a in scene.get("audit", [])][-100:]
        out["media_index"] = {aid: {"title": a.get("title"), "type": a.get("type"), "current_version": a.get("current_version"),
                                    "license_revoked": bool(a.get("license_revoked")), "withdrawn": bool(a.get("withdrawn")),
                                    "versions": {str(v["version"]): v.get("review_status") for v in a["versions"]}}
                              for aid, a in lib["assets"].items()}
        return out


def create_scene(payload: dict, actor: str) -> dict:
    scene_id = str(payload.get("scene_id") or "").strip() or ("s-" + uuid.uuid4().hex[:8])
    if not SCENE_ID_RE.fullmatch(scene_id):
        raise biz(42228, "场景 ID 仅允许小写字母、数字、连字符（3–64 字符）。", 422)
    title, word, sense_id, meaning = (str(payload.get(k) or "").strip() for k in ("title", "word", "sense_id", "meaning_zh"))
    if not all((title, word, sense_id, meaning)):
        raise biz(42229, "请填写场景标题、词头、义项 ID 和中文释义。", 422)
    stages = _normalize_stages(payload.get("stages"))
    with _LOCK:
        data = _scenes()
        if scene_id in data["scenes"]:
            raise biz(40920, "场景 ID 已存在。", 409)
        now = now_iso()
        scene = {
            "id": scene_id, "title": title[:160], "word": word[:120], "sense_id": sense_id[:80], "meaning_zh": meaning[:200],
            "stages": stages, "bindings": [], "status": "draft", "revision": 1, "active_version": None,
            "releases": [], "created_by": str(actor), "created_at": now, "updated_at": now, "audit": [],
        }
        _audit(scene, actor, "scene_created")
        data["scenes"][scene_id] = scene
        _write(data_root() / "scenes.json", data)
        return _admin_scene(scene, _library())


def update_scene(scene_id: str, payload: dict, actor: str) -> dict:
    with _LOCK:
        data = _scenes()
        scene = data["scenes"].get(scene_id)
        if not scene:
            raise biz(40420, "场景不存在。", 404)
        if int(payload.get("revision", -1)) != int(scene["revision"]):
            raise biz(40921, "场景已被其他人修改，请刷新后再编辑。", 409)
        for key in ("title", "word", "sense_id", "meaning_zh"):
            if key in payload and payload[key] is not None:
                val = str(payload[key]).strip()
                if not val:
                    raise biz(42229, f"{key} 不能为空。", 422)
                scene[key] = val[:200]
        if payload.get("stages") is not None:
            scene["stages"] = _normalize_stages(payload["stages"])
        scene["revision"] = int(scene["revision"]) + 1
        if scene["status"] in {"published", "in_review", "approved", "rejected", "unpublished"}:
            scene["status"] = "draft"
        scene["updated_at"] = now_iso()
        stale = [b["binding_id"] for b in scene["bindings"] if b["sentence_fp"] != scene["stages"][b["stage"]]["sentence_fp"]]
        _audit(scene, actor, "scene_edited", stale_bindings=stale)
        _write(data_root() / "scenes.json", data)
        return _admin_scene(scene, _library())


def _check_revision(scene: dict, revision: int | None) -> None:
    if revision is not None and int(revision) != int(scene["revision"]):
        raise biz(40921, "场景已被其他人修改，请刷新后重试。", 409)


def submit_scene(scene_id: str, revision: int | None, actor: str) -> dict:
    with _LOCK:
        data = _scenes()
        scene = data["scenes"].get(scene_id)
        if not scene:
            raise biz(40420, "场景不存在。", 404)
        _check_revision(scene, revision)
        if scene["status"] not in {"draft", "rejected"}:
            raise biz(40922, f"当前状态（{scene['status']}）不能提交审核。", 409)
        scene["status"] = "in_review"
        scene["revision"] += 1
        scene["updated_at"] = now_iso()
        _audit(scene, actor, "scene_submitted")
        _write(data_root() / "scenes.json", data)
        return _admin_scene(scene, _library())


def decide_scene(scene_id: str, decision: str, revision: int | None, reason: str, actor: str) -> dict:
    if decision not in {"approve", "reject"}:
        raise biz(42230, "审核结论无效。", 422)
    with _LOCK:
        data = _scenes()
        scene = data["scenes"].get(scene_id)
        if not scene:
            raise biz(40420, "场景不存在。", 404)
        _check_revision(scene, revision)
        if scene["status"] != "in_review":
            raise biz(40923, "只有待审核场景才能审核。", 409)
        reason = str(reason or "").strip()
        if decision == "reject" and not reason:
            raise biz(42231, "退回场景必须填写原因。", 422)
        scene["status"] = "approved" if decision == "approve" else "rejected"
        scene["revision"] += 1
        scene["updated_at"] = now_iso()
        scene["last_review_reason"] = reason[:500]
        _audit(scene, actor, "scene_" + decision, reason=reason[:500])
        _write(data_root() / "scenes.json", data)
        return _admin_scene(scene, _library())


def bind_asset(scene_id: str, payload: dict, actor: str) -> dict:
    with _LOCK:
        data = _scenes()
        lib = _library()
        scene = data["scenes"].get(scene_id)
        if not scene:
            raise biz(40420, "场景不存在。", 404)
        _check_revision(scene, payload.get("revision"))
        stage = payload.get("stage")
        role = payload.get("role")
        if stage not in STAGES:
            raise biz(42232, "绑定阶段无效。", 422)
        if role not in ROLES:
            raise biz(42233, "绑定角色只能是 image / audio / video。", 422)
        asset = lib["assets"].get(payload.get("asset_id"))
        if not asset:
            raise biz(40410, "资源不存在。", 404)
        vno = int(payload.get("asset_version") or 0)
        ver = next((v for v in asset["versions"] if int(v["version"]) == vno), None)
        if not ver:
            raise biz(40411, "资源版本不存在。", 404)
        if asset["type"] != role:
            raise biz(42234, "绑定角色与媒体真实类型不一致。", 422)
        if asset.get("license_revoked") or asset.get("withdrawn"):
            raise biz(40924, "许可已撤销或已下架的媒体不能绑定到场景。", 409)
        if ver.get("review_status") != "approved":
            raise biz(40925, "未通过审核的媒体不能绑定到场景；请先完成资源审核。", 409)
        start_ms, end_ms = payload.get("start_ms"), payload.get("end_ms")
        if role == "video":
            if start_ms is None or end_ms is None or int(start_ms) < 0 or int(end_ms) <= int(start_ms):
                raise biz(42235, "视频绑定需要 0 ≤ start_ms < end_ms。", 422)
            if ver.get("duration_ms") and int(end_ms) > int(ver["duration_ms"]):
                raise biz(42236, "视频片段超出视频时长。", 422)
        siblings = [b for b in scene["bindings"] if b["stage"] == stage and b["role"] == role]
        order = payload.get("order")
        if order is None:
            order = (max([int(b.get("order", 0)) for b in siblings], default=-1)) + 1
        order = int(order)
        if any(int(b.get("order", 0)) == order for b in siblings):
            raise biz(42237, "同一阶段同一角色的排序号已存在。", 422)
        binding = {
            "binding_id": "b-" + uuid.uuid4().hex[:10], "stage": stage, "sentence_fp": scene["stages"][stage]["sentence_fp"],
            "asset_id": asset["asset_id"], "asset_version": vno, "role": role, "order": order,
            "start_ms": int(start_ms) if start_ms is not None else None, "end_ms": int(end_ms) if end_ms is not None else None,
            "created_at": now_iso(), "created_by": str(actor),
        }
        scene["bindings"].append(binding)
        if scene["status"] in {"published", "in_review", "approved", "rejected", "unpublished"}:
            scene["status"] = "draft"
        scene["revision"] += 1
        scene["updated_at"] = now_iso()
        _audit(scene, actor, "binding_added", binding_id=binding["binding_id"], stage=stage, role=role,
               asset_id=asset["asset_id"], asset_version=vno)
        _write(data_root() / "scenes.json", data)
        return _admin_scene(scene, lib)


def remove_binding(scene_id: str, binding_id: str, revision: int | None, actor: str) -> dict:
    with _LOCK:
        data = _scenes()
        scene = data["scenes"].get(scene_id)
        if not scene:
            raise biz(40420, "场景不存在。", 404)
        _check_revision(scene, revision)
        binding = next((b for b in scene["bindings"] if b["binding_id"] == binding_id), None)
        if not binding:
            raise biz(40421, "绑定不存在。", 404)
        scene["bindings"] = [b for b in scene["bindings"] if b["binding_id"] != binding_id]
        if scene["status"] in {"published", "in_review", "approved", "rejected", "unpublished"}:
            scene["status"] = "draft"
        scene["revision"] += 1
        scene["updated_at"] = now_iso()
        _audit(scene, actor, "binding_removed", binding_id=binding_id, stage=binding.get("stage"), asset_id=binding.get("asset_id"))
        _write(data_root() / "scenes.json", data)
        return _admin_scene(scene, _library())


def reorder_bindings(scene_id: str, stage: str, role: str, ordered_ids: list[str], revision: int | None, actor: str) -> dict:
    with _LOCK:
        data = _scenes()
        scene = data["scenes"].get(scene_id)
        if not scene:
            raise biz(40420, "场景不存在。", 404)
        _check_revision(scene, revision)
        if stage not in STAGES or role not in ROLES:
            raise biz(42232, "阶段或角色无效。", 422)
        siblings = [b for b in scene["bindings"] if b["stage"] == stage and b["role"] == role]
        ids = {b["binding_id"] for b in siblings}
        if set(ordered_ids) != ids:
            raise biz(42238, "排序列表必须恰好包含该阶段该角色的全部绑定。", 422)
        for idx, bid in enumerate(ordered_ids):
            next(b for b in siblings if b["binding_id"] == bid)["order"] = idx
        if scene["status"] in {"published", "in_review", "approved", "rejected", "unpublished"}:
            scene["status"] = "draft"
        scene["revision"] += 1
        scene["updated_at"] = now_iso()
        _audit(scene, actor, "binding_reordered", stage=stage, role=role, order=ordered_ids)
        _write(data_root() / "scenes.json", data)
        return _admin_scene(scene, _library())


def publish_scene(scene_id: str, revision: int | None, reason: str, actor: str) -> dict:
    with _LOCK:
        data = _scenes()
        lib = _library()
        scene = data["scenes"].get(scene_id)
        if not scene:
            raise biz(40420, "场景不存在。", 404)
        _check_revision(scene, revision)
        if scene["status"] != "approved":
            raise biz(40926, "场景必须先通过审核才能发布。", 409)
        snapshot = _snapshot(scene)
        issues = _snapshot_issues(snapshot, lib)
        if issues:
            text = "；".join(f"{i['code']}: {i['message']}" for i in issues[:6])
            _audit(scene, actor, "scene_publish_blocked", issues=issues)
            _write(data_root() / "scenes.json", data)
            raise biz(42240, f"发布前检查未通过：{text}", 422)
        new_version = max([int(r["version"]) for r in scene["releases"]], default=0) + 1
        release = {"version": new_version, "at": now_iso(), "by": str(actor), "reason": str(reason or "").strip()[:500],
                   "restored_from": None, "snapshot": copy.deepcopy(snapshot)}
        scene["releases"].append(release)
        scene["active_version"] = new_version
        scene["status"] = "published"
        scene["revision"] += 1
        scene["updated_at"] = now_iso()
        _audit(scene, actor, "scene_published", version=new_version, reason=release["reason"])
        _write(data_root() / "scenes.json", data)
        return _admin_scene(scene, lib)


def unpublish_scene(scene_id: str, revision: int | None, reason: str, actor: str) -> dict:
    reason = str(reason or "").strip()
    if not reason:
        raise biz(42239, "请填写下架原因。", 422)
    with _LOCK:
        data = _scenes()
        scene = data["scenes"].get(scene_id)
        if not scene:
            raise biz(40420, "场景不存在。", 404)
        _check_revision(scene, revision)
        if scene.get("active_version") is None:
            raise biz(40927, "场景当前未发布。", 409)
        prev = scene["active_version"]
        scene["active_version"] = None
        scene["status"] = "unpublished"
        scene["revision"] += 1
        scene["updated_at"] = now_iso()
        _audit(scene, actor, "scene_unpublished", from_version=prev, reason=reason[:500])
        _write(data_root() / "scenes.json", data)
        return _admin_scene(scene, _library())


def list_versions(scene_id: str) -> dict:
    with _LOCK:
        data = _scenes()
        scene = data["scenes"].get(scene_id)
        if not scene:
            raise biz(40420, "场景不存在。", 404)
        return {"scene_id": scene_id, "active_version": scene.get("active_version"),
                "items": [{"version": r["version"], "at": r["at"], "by": r["by"], "reason": r.get("reason", ""),
                           "restored_from": r.get("restored_from"), "active": r["version"] == scene.get("active_version"),
                           "bindings": len(r.get("snapshot", {}).get("bindings", []))} for r in reversed(scene["releases"])]}


def diff_versions(scene_id: str, from_v: int, to_v: int) -> dict:
    with _LOCK:
        data = _scenes()
        scene = data["scenes"].get(scene_id)
        if not scene:
            raise biz(40420, "场景不存在。", 404)
        a = next((r for r in scene["releases"] if int(r["version"]) == int(from_v)), None)
        b = next((r for r in scene["releases"] if int(r["version"]) == int(to_v)), None)
        if not a or not b:
            raise biz(40411, "指定的发布版本不存在。", 404)
        sa, sb = a["snapshot"], b["snapshot"]
        changes: list[dict] = []
        for key in ("title", "word", "sense_id", "meaning_zh"):
            if sa.get(key) != sb.get(key):
                changes.append({"field": key, "from": sa.get(key), "to": sb.get(key)})
        for stage in STAGES:
            for key in ("sentence", "translation", "answer", "prompt", "hint", "mask"):
                va, vb = sa["stages"][stage].get(key), sb["stages"][stage].get(key)
                if va != vb:
                    changes.append({"field": f"stages.{stage}.{key}", "from": va, "to": vb})
        def sig(snap: dict) -> list[str]:
            return [f"{b['stage']}:{b['role']}:{b['asset_id']}@{b['asset_version']}:{b['order']}:{b['sentence_fp']}:{b.get('start_ms')}-{b.get('end_ms')}"
                    for b in sorted(snap.get("bindings", []), key=lambda x: (STAGES.index(x["stage"]), x["role"], int(x.get("order", 0))))]
        ba, bb = sig(sa), sig(sb)
        if ba != bb:
            changes.append({"field": "bindings", "from": ba, "to": bb})
        return {"scene_id": scene_id, "from": int(from_v), "to": int(to_v), "changes": changes}


def rollback_scene(scene_id: str, version: int, reason: str, revision: int | None, actor: str) -> dict:
    with _LOCK:
        data = _scenes()
        lib = _library()
        scene = data["scenes"].get(scene_id)
        if not scene:
            raise biz(40420, "场景不存在。", 404)
        _check_revision(scene, revision)
        target = next((r for r in scene["releases"] if int(r["version"]) == int(version)), None)
        if not target:
            raise biz(40411, "要回滚的发布版本不存在。", 404)
        snapshot = copy.deepcopy(target["snapshot"])
        issues = _snapshot_issues(snapshot, lib)
        if issues:
            text = "；".join(f"{i['code']}: {i['message']}" for i in issues[:6])
            _audit(scene, actor, "scene_rollback_blocked", target_version=int(version), issues=issues)
            _write(data_root() / "scenes.json", data)
            raise biz(40928, f"回滚被拒绝（禁止重新发布已撤销许可、已下架、未审核或损坏的资源）：{text}", 409)
        scene["stages"] = snapshot["stages"]
        scene["bindings"] = snapshot["bindings"]
        for key in ("title", "word", "sense_id", "meaning_zh"):
            scene[key] = snapshot[key]
        new_version = max(int(r["version"]) for r in scene["releases"]) + 1
        scene["releases"].append({"version": new_version, "at": now_iso(), "by": str(actor), "reason": str(reason or "").strip()[:500],
                                  "restored_from": int(version), "snapshot": snapshot})
        scene["active_version"] = new_version
        scene["status"] = "published"
        scene["revision"] += 1
        scene["updated_at"] = now_iso()
        _audit(scene, actor, "scene_rollback", version=new_version, restored_from=int(version), reason=str(reason or "")[:500])
        _write(data_root() / "scenes.json", data)
        return _admin_scene(scene, lib)


# ------------------------------------------------------------------ learner API
def _active_snapshot(scene: dict) -> tuple[int, dict] | None:
    if scene.get("active_version") is None:
        return None
    rel = next((r for r in scene.get("releases", []) if int(r["version"]) == int(scene["active_version"])), None)
    if not rel:
        return None
    return int(rel["version"]), rel["snapshot"]


def learner_list() -> dict:
    with _LOCK:
        data = _scenes()
        lib = _library()
        items = []
        for scene in data["scenes"].values():
            active = _active_snapshot(scene)
            if not active:
                continue
            version, snap = active
            available = [b for b in snap.get("bindings", []) if _binding_state(b, snap, lib)["state"] == "ok"]
            items.append({
                "scene_id": scene["id"], "title": snap["title"], "word": snap["word"], "sense_id": snap["sense_id"],
                "meaning_zh": snap["meaning_zh"], "version": version, "stages": list(STAGES),
                "media_count": len(available), "media_roles": sorted({b["role"] for b in available}),
                "origin": sorted({(next((v for v in lib["assets"].get(b["asset_id"], {}).get("versions", []) if int(v["version"]) == int(b["asset_version"])), None) or {}).get("origin", "") for b in available} - {""}),
            })
        items.sort(key=lambda x: (x["word"], x["scene_id"]))
        return {"items": items, "total": len(items)}


def learner_locked_scene(scene_id: str) -> dict:
    with _LOCK:
        data = _scenes()
        scene = data["scenes"].get(scene_id)
        if not scene:
            raise biz(40420, "场景不存在。", 404)
        active = _active_snapshot(scene)
        if not active:
            raise biz(40422, "该场景尚未发布或已下架。", 404)
        version, snap = active
        stages = []
        for stage in STAGES:
            st = snap["stages"][stage]
            stages.append({
                "stage": stage, "label": STAGE_LABELS[stage], "masked_sentence": _masked(st, snap.get("word", "")),
                "prompt": st["prompt"], "has_hint": bool(st.get("hint")),
                "input_kind": "self_report" if stage == "review" else "text",
            })
        # Deliberately no sentence, translation, media, asset ids, filenames, subtitles, alt text or sources here.
        return {"scene_id": scene["id"], "version": version, "title": snap["title"], "word": snap["word"],
                "sense_id": snap["sense_id"], "meaning_zh": snap["meaning_zh"], "stages": stages,
                "locked_notice": "答题前不返回图片、音频、视频、字幕、完整句子、来源或无障碍说明；提交后按句展示已审核且可用的资源。",
                "acoustic_score": None,
                "score_policy": {"acoustic_score": None, "note": "未接入并验证声学模型：不显示声学评分，文字转写仅用于文本评价。"}}


def learner_hint(scene_id: str, stage: str) -> dict:
    if stage not in STAGES:
        raise biz(42232, "阶段无效。", 422)
    with _LOCK:
        data = _scenes()
        scene = data["scenes"].get(scene_id)
        active = _active_snapshot(scene) if scene else None
        if not active:
            raise biz(40422, "该场景尚未发布或已下架。", 404)
        _, snap = active
        hint = snap["stages"][stage].get("hint") or "请再读一遍被打码的句子，注意搭配和上下文。"
        return {"scene_id": scene_id, "stage": stage, "hint": hint, "leaks_media": False}


def _media_payload(binding: dict, lib: dict) -> tuple[dict | None, dict | None]:
    state = _binding_state(binding, {}, lib)
    # sentence fingerprint already checked at release time; here check assets dynamically
    asset = lib["assets"].get(binding.get("asset_id"))
    ver = next((v for v in (asset or {}).get("versions", []) if int(v["version"]) == int(binding.get("asset_version") or 0)), None)
    if not asset or not ver:
        return None, {"role": binding.get("role"), "binding_id": binding.get("binding_id"), "reason": "asset_missing", "message": "绑定的资源不存在。"}
    if asset.get("license_revoked"):
        return None, {"role": binding.get("role"), "binding_id": binding.get("binding_id"), "asset_id": asset["asset_id"], "reason": "license_revoked", "message": "媒体许可已撤销，已回退到文字/发音。"}
    if asset.get("withdrawn"):
        return None, {"role": binding.get("role"), "binding_id": binding.get("binding_id"), "asset_id": asset["asset_id"], "reason": "asset_withdrawn", "message": "媒体已下架，已回退到文字/发音。"}
    if ver.get("review_status") != "approved":
        return None, {"role": binding.get("role"), "binding_id": binding.get("binding_id"), "asset_id": asset["asset_id"], "reason": "not_approved", "message": "媒体未审核，已回退到文字/发音。"}
    if asset.get("type") != binding.get("role"):
        return None, {"role": binding.get("role"), "binding_id": binding.get("binding_id"), "asset_id": asset["asset_id"], "reason": "role_mismatch", "message": "媒体类型不匹配，已忽略。"}
    issues = _version_issues(asset, ver, require_metadata=False)
    # only integrity/file problems block here; license/review already handled above
    integrity = [i for i in issues if i["code"] in {"file_missing", "checksum_mismatch", "file_type_changed"} or i["code"].startswith("corrupt_file") or i["code"].startswith("invalid_")]
    if integrity:
        return None, {"role": binding.get("role"), "binding_id": binding.get("binding_id"), "asset_id": asset["asset_id"], "reason": integrity[0]["code"], "message": "媒体文件损坏或校验失败，已回退到文字/发音。"}
    item = {
        "binding_id": binding["binding_id"], "asset_id": asset["asset_id"], "asset_version": int(ver["version"]),
        "role": binding["role"], "type": asset["type"], "mime": ver["mime"], "format": ver.get("format"),
        "size": ver.get("size"), "sha256": ver.get("sha256"), "width": ver.get("width"), "height": ver.get("height"),
        "duration_ms": ver.get("duration_ms"), "language": ver.get("language"), "alt_text": ver.get("alt_text"),
        "subtitles": ver.get("subtitles") or [], "crop_preview": ver.get("crop_preview") or {},
        "start_ms": binding.get("start_ms"), "end_ms": binding.get("end_ms"),
        "source": ver.get("source"), "author": ver.get("author"), "license": ver.get("license"),
        "license_basis": ver.get("license_basis"), "attribution": ver.get("attribution"), "origin": ver.get("origin"),
        "is_test_asset": ver.get("origin") == "self_authored_test",
        "offline_ok": bool(ver.get("offline_ok", True)), "offline_key": f"p12:{asset['asset_id']}@{int(ver['version'])}",
        "url": f"/api/v1/p12/assets/{asset['asset_id']}/versions/{int(ver['version'])}/file",
        "title": asset.get("title"),
    }
    return item, None


def answer_scene(scene_id: str, stage: str, answer: str, hint_used: bool, user: Any) -> dict:
    if stage not in STAGES:
        raise biz(42232, "阶段无效。", 422)
    given = str(answer or "").strip()
    if not given or len(given) > 300:
        raise biz(42241, "请输入 1–300 字符的答案。", 422)
    with _LOCK:
        data = _scenes()
        lib = _library()
        scene = data["scenes"].get(scene_id)
        if not scene:
            raise biz(40420, "场景不存在。", 404)
        active = _active_snapshot(scene)
        if not active:
            raise biz(40422, "该场景尚未发布或已下架。", 404)
        version, snap = active
        st = snap["stages"][stage]
        accepted = [st["answer"]] + list(st.get("accepted_answers") or [])
        correct = norm_answer(given) in {norm_answer(x) for x in accepted}
        media, unavailable = [], []
        for binding in sorted([b for b in snap.get("bindings", []) if b["stage"] == stage and _binding_state(b, snap, lib)["state"] in {"ok"}],
                              key=lambda b: (b["role"], int(b.get("order", 0)))):
            item, bad = _media_payload(binding, lib)
            if item:
                media.append(item)
            elif bad:
                unavailable.append(bad)
        # Bindings that were already broken at answer time (revoked/withdrawn/unapproved) must be reported too.
        for binding in snap.get("bindings", []):
            if binding["stage"] != stage:
                continue
            st_state = _binding_state(binding, snap, lib)["state"]
            if st_state != "ok":
                item, bad = _media_payload(binding, lib)
                if bad:
                    unavailable.append(bad)
        roles_ok = {m["role"] for m in media}
        if "audio" in roles_ok:
            audio_fallback = "asset"
        else:
            audio_fallback = "browser_tts_then_text" if not any(u["role"] == "audio" for u in unavailable) else "browser_tts_then_text"
        result = {
            "scene_id": scene_id, "version": version, "stage": stage, "stage_label": STAGE_LABELS[stage],
            "correct": correct, "expected_answer": st["answer"], "full_sentence": st["sentence"], "translation": st["translation"],
            "hint_used": bool(hint_used), "graded_with_hint": bool(hint_used),
            "media": media, "unavailable_media": unavailable,
            "fallback": {"audio": audio_fallback, "audio_text_fallback": True,
                         "image": "asset" if "image" in roles_ok else "text_only",
                         "video": "asset" if "video" in roles_ok else "none",
                         "note": "无可靠资源时回退到完整文字与设备 TTS/静默文字；TTS 失败不显示发音评分。"},
            "score_policy": {"acoustic_score": None, "acoustic_model": "not_configured", "text_transcription_only": True,
                             "note": "未接入并验证声学模型：不显示声学评分；文字转写仅用于文本评价。"},
            "practice_recorded": True,
        }
        records = _practice()
        records["records"].append({
            "at": now_iso(), "user_id": str(getattr(user, "id", "")), "scene_id": scene_id, "scene_version": version,
            "stage": stage, "correct": correct, "hint_used": bool(hint_used), "graded_with_hint": bool(hint_used),
            "media_ids": [f"{m['asset_id']}@{m['asset_version']}" for m in media],
            "unavailable_reasons": [u["reason"] for u in unavailable], "acoustic_score": None,
        })
        records["records"] = records["records"][-2000:]
        _write(data_root() / "practice.json", records)
        return result


def learner_offline_manifest(scene_id: str) -> dict:
    """Downloadable resource manifest (no alt/captions/translation) for offline prefetch."""
    with _LOCK:
        data = _scenes()
        lib = _library()
        scene = data["scenes"].get(scene_id)
        active = _active_snapshot(scene) if scene else None
        if not active:
            raise biz(40422, "该场景尚未发布或已下架。", 404)
        version, snap = active
        items, seen = [], set()
        for binding in sorted(snap.get("bindings", []), key=lambda b: (STAGES.index(b["stage"]), b["role"], int(b.get("order", 0)))):
            asset = lib["assets"].get(binding.get("asset_id"))
            ver = next((v for v in (asset or {}).get("versions", []) if int(v["version"]) == int(binding.get("asset_version") or 0)), None)
            if not asset or not ver or not ver.get("offline_ok", True):
                continue
            if _binding_state(binding, snap, lib)["state"] != "ok":
                continue
            key = f"p12:{asset['asset_id']}@{int(ver['version'])}"
            if key in seen:
                continue
            seen.add(key)
            items.append({"offline_key": key, "asset_id": asset["asset_id"], "asset_version": int(ver["version"]),
                          "role": binding["role"], "stage": binding["stage"], "mime": ver["mime"], "size": ver["size"],
                          "sha256": ver["sha256"], "url": f"/api/v1/p12/assets/{asset['asset_id']}/versions/{int(ver['version'])}/file",
                          "title": asset.get("title")})
        return {"scene_id": scene_id, "version": version, "word": snap["word"], "title": snap["title"],
                "items": items, "total_bytes": sum(int(i["size"] or 0) for i in items)}


def learner_records(user: Any, scene_id: str | None = None, limit: int = 50) -> dict:
    uid = str(getattr(user, "id", ""))
    with _LOCK:
        rows = [r for r in _practice()["records"] if r.get("user_id") == uid]
    if scene_id:
        rows = [r for r in rows if r.get("scene_id") == scene_id]
    rows = rows[-max(1, min(int(limit), 200)):][::-1]
    summary = {s: {"attempts": 0, "correct": 0, "hint_used": 0} for s in STAGES}
    for r in rows:
        item = summary.setdefault(r["stage"], {"attempts": 0, "correct": 0, "hint_used": 0})
        item["attempts"] += 1
        item["correct"] += 1 if r.get("correct") else 0
        item["hint_used"] += 1 if r.get("hint_used") else 0
    return {"records": rows, "summary": summary, "scope": "server_shared_p12_store", "acoustic_score": None}


# ------------------------------------------------------------------ admin export/audit
def library_snapshot() -> tuple[dict, dict]:
    with _LOCK:
        return _library(), _scenes()