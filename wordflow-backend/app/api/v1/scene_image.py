"""Scene illustration endpoints for the picture-memory practice.

These two routes are intentionally open to any client that holds the shared
client token: they serve public, license-cleared media and never touch user
data, so requiring a login would only block study on a not-yet-signed-in
device. Everything else under /api/v1/ai still requires a user token.
"""
import json
import re
from pathlib import Path

from fastapi import APIRouter, Query, Response
from pydantic import ValidationError

from app.core.config import settings
from app.core.exceptions import AppBusinessError
from app.services.ai import scene_image as service
from app.services.ai.scene_image import SceneImageRequest

router = APIRouter(prefix="/ai/scene-image", tags=["Scene images"])

KEY_PATTERN = re.compile(r"^[0-9a-f]{16}$")
MEDIA_TYPES = {"jpg": "image/jpeg", "png": "image/png", "webp": "image/webp", "gif": "image/gif"}


def _public(meta: dict) -> dict:
    return {
        "key": meta["key"],
        "asset_id": meta.get("asset_id") or meta["key"],
        "word": meta.get("word"),
        "sense": int(meta.get("sense") or 0),
        "slot": int(meta.get("slot") or 0),
        "provider": meta.get("provider"),
        "provider_name": meta.get("provider_name"),
        "license": meta.get("license"),
        "author": meta.get("author"),
        "source_url": meta.get("source_url"),
        "attribution": meta.get("attribution"),
        "width": meta.get("width"),
        "height": meta.get("height"),
        "cached": bool(meta.get("cached")),
        "audit_status": meta.get("audit_status") or "APPROVED",
        "audit_score": meta.get("audit_score"),
        "audit_reasons": meta.get("audit_reasons") or [],
        "audit_source": meta.get("audit_source") or "auto-heuristic-v1",
        "url": f"/api/v1/ai/scene-image/file?key={meta['key']}",
    }


@router.get("")
async def scene_image(
    word: str = Query(min_length=1, max_length=80),
    meaning_zh: str = Query(default="", max_length=120),
    scene_zh: str = Query(default="", max_length=120),
    sentence: str = Query(default="", max_length=300),
    variant: int = Query(default=0, ge=0, le=50),
    sense: int = Query(default=0, ge=0, le=40),
):
    try:
        request = SceneImageRequest(word=word, meaning_zh=meaning_zh, scene_zh=scene_zh,
                                    sentence=sentence, variant=variant, sense=sense)
    except ValidationError as exc:
        raise AppBusinessError(42201, "请输入英文单词或短语。", 422) from exc
    meta = await service.provide(request)
    return {"code": 0, "message": "ok", "data": _public(meta)}


@router.get("/audit")
def scene_audit_state(word: str = Query(min_length=1, max_length=80)):
    """What the server knows about this word's pictures — used by the review console."""
    book = service.slot_book().get(f"{' '.join(word.lower().split())}#s0", [])
    index = service.audit.AuditIndex(service.index_path())
    entries = [{"asset": item.get("asset"), "slot": item.get("slot"),
                "status": item.get("status"), "score": item.get("score"),
                "reasons": item.get("reasons"), "title": item.get("title")}
               for item in index.entries.values() if item.get("word") == word.lower()]
    return {"code": 0, "message": "ok",
            "data": {"word": word, "mode": settings.scene_audit_mode,
                     "slots": len(book), "entries": entries,
                     "source_health": service.source_health()}}


@router.get("/file")
def scene_image_file(key: str = Query(min_length=16, max_length=16)):
    if not KEY_PATTERN.match(key):
        raise AppBusinessError(40407, "配图不存在。", 404)
    meta_file: Path = service._meta_path(key)
    if not meta_file.exists():
        raise AppBusinessError(40407, "配图不存在。", 404)
    try:
        meta = json.loads(meta_file.read_text(encoding="utf-8"))
    except (OSError, ValueError) as exc:
        raise AppBusinessError(40407, "配图不存在。", 404) from exc
    if meta.get("audit_status") == "REJECTED_CONTENT":
        raise AppBusinessError(40407, "该配图未通过内容审核。", 404)
    ext = meta.get("ext", "jpg")
    image = service.media_root() / f"{key}.{ext}"
    if not image.exists():
        raise AppBusinessError(40407, "配图不存在。", 404)
    return Response(
        content=image.read_bytes(),
        media_type=MEDIA_TYPES.get(ext, "application/octet-stream"),
        headers={"Cache-Control": "public, max-age=31536000, immutable"},
    )
