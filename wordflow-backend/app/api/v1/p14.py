"""P14 HTTP API: learning events, unified stats, FSRS variant, reports, challenges, achievements, admin."""
from __future__ import annotations

from typing import Any

from fastapi import APIRouter, Body, Depends, Query, Response

from app.api.deps import get_current_user
from app.models.all_models import UserModel
from app.services.p14 import fsrs, store

router = APIRouter(prefix="/p14", tags=["P14 Analytics, Reports & Achievements"])


def ok(data: Any) -> dict:
    return {"code": 0, "message": "ok", "data": data}


@router.get("/definitions")
def definitions():
    return ok(store.definitions())


@router.post("/events")
def ingest_events(body: dict[str, Any] = Body(...), user: UserModel = Depends(get_current_user)):
    return ok(store.ingest_events(user, body, received_ms=body.get("received_at") if isinstance(body.get("received_at"), int) else None))


@router.get("/events")
def list_events(limit: int = Query(50, ge=1, le=200), offset: int = Query(0, ge=0), type: str = Query(""),
                user: UserModel = Depends(get_current_user)):
    return ok(store.list_events(user, limit=limit, offset=offset, event_type=type))


@router.patch("/events/{event_id}")
def patch_event(event_id: str, body: dict[str, Any] = Body(...), user: UserModel = Depends(get_current_user)):
    return ok(store.patch_event(user, event_id, body))


@router.post("/events/{event_id}/revoke")
def revoke_event(event_id: str, body: dict[str, Any] | None = Body(default=None), user: UserModel = Depends(get_current_user)):
    return ok(store.revoke_event(user, event_id, body or {}))


@router.post("/events/import-p13")
def import_p13(body: dict[str, Any] | None = Body(default=None), user: UserModel = Depends(get_current_user)):
    return ok(store.import_p13_events(user, body or {}))


@router.get("/stats/overview")
def stats_overview(range: str = Query("7d"), tz: str | None = Query(None), as_of: str | None = Query(None),
                   from_: str | None = Query(None, alias="from"), to: str | None = Query(None),
                   book_id: str = Query(""), system_id: str = Query(""), question_type: str = Query(""),
                   scenario: str = Query(""), as_of_ms: int | None = Query(None), nocache: bool = Query(False),
                   user: UserModel = Depends(get_current_user)):
    return ok(store.stats_overview(user, {"range": range, "tz": tz, "as_of": as_of, "from": from_, "to": to,
                                          "book_id": book_id, "system_id": system_id, "question_type": question_type,
                                          "scenario": scenario, "as_of_ms": as_of_ms, "nocache": nocache}))


@router.get("/reconcile")
def reconcile(range: str = Query("30d"), tz: str | None = Query(None), as_of: str | None = Query(None),
              from_: str | None = Query(None, alias="from"), to: str | None = Query(None),
              book_id: str = Query(""), system_id: str = Query(""), question_type: str = Query(""),
              scenario: str = Query(""), user: UserModel = Depends(get_current_user)):
    return ok(store.reconcile(user, {"range": range, "tz": tz, "as_of": as_of, "from": from_, "to": to,
                                     "book_id": book_id, "system_id": system_id, "question_type": question_type,
                                     "scenario": scenario}))


@router.delete("/cache")
def cache_clear(all: bool = Query(False), user: UserModel = Depends(get_current_user)):
    return ok(store.cache_clear(user, all_users=all))


@router.get("/settings")
def get_settings(user: UserModel = Depends(get_current_user)):
    return ok(store.get_prefs(user))


@router.put("/settings")
def put_settings(body: dict[str, Any] = Body(...), user: UserModel = Depends(get_current_user)):
    return ok(store.set_prefs(user, body))


@router.get("/reports")
def list_reports(user: UserModel = Depends(get_current_user)):
    return ok(store.list_reports(user))


@router.post("/reports/generate")
def generate_report(body: dict[str, Any] | None = Body(default=None), user: UserModel = Depends(get_current_user)):
    return ok(store.generate_report(user, body or {}))


@router.get("/reports/{report_id}")
def get_report(report_id: str, user: UserModel = Depends(get_current_user)):
    return ok(store.get_report(user, report_id))


@router.delete("/reports/{report_id}")
def delete_report(report_id: str, user: UserModel = Depends(get_current_user)):
    return ok(store.delete_report(user, report_id))


@router.post("/reports/{report_id}/recompute")
def recompute_report(report_id: str, user: UserModel = Depends(get_current_user)):
    return ok(store.recompute_report(user, report_id))


@router.get("/reports/{report_id}/export")
def export_report(report_id: str, format: str = Query("csv"), user: UserModel = Depends(get_current_user)):
    if format == "csv":
        content = store.export_report_csv(user, report_id)
        return Response(content=content.encode("utf-8"), media_type="text/csv; charset=utf-8",
                        headers={"Content-Disposition": f'attachment; filename="wordflow-{report_id}.csv"'})
    if format == "pdf":
        content = store.export_report_pdf(user, report_id)
        return Response(content=content, media_type="application/pdf",
                        headers={"Content-Disposition": f'attachment; filename="wordflow-{report_id}.pdf"'})
    return Response(content=b"unsupported format", status_code=422, media_type="text/plain")


@router.post("/reports/{report_id}/share")
def share_report(report_id: str, user: UserModel = Depends(get_current_user)):
    return ok(store.share_report(user, report_id))


@router.delete("/shares/{token}")
def revoke_share(token: str, user: UserModel = Depends(get_current_user)):
    return ok(store.revoke_share(user, token))


@router.get("/shared/{token}")
def get_shared(token: str):
    return ok(store.get_shared(token))


@router.get("/challenges/today")
def today_challenges(tz: str | None = Query(None), as_of: str | None = Query(None), user: UserModel = Depends(get_current_user)):
    return ok(store.get_today_challenges(user, tz, as_of))


@router.post("/challenges/{challenge_id}/complete")
def complete_challenge(challenge_id: str, body: dict[str, Any] | None = Body(default=None), user: UserModel = Depends(get_current_user)):
    return ok(store.complete_challenge(user, challenge_id, body or {}))


@router.get("/achievements")
def achievements(user: UserModel = Depends(get_current_user)):
    return ok(store.list_achievements(user))


@router.post("/achievements/evaluate")
def evaluate_achievements(user: UserModel = Depends(get_current_user)):
    return ok(store.evaluate_achievements(user))


@router.get("/admin/analytics")
def admin_analytics(as_of_ms: int | None = Query(None), user: UserModel = Depends(get_current_user)):
    return ok(store.admin_analytics(user, {"as_of_ms": as_of_ms}))


@router.get("/fsrs/model")
def fsrs_model():
    return ok({"model": fsrs.MODEL_ID, "params": fsrs.PARAMS, "note": fsrs.MODEL_NOTE,
               "ratings": fsrs.RATINGS, "official_fsrs_scheduler_present": False})


@router.get("/fsrs/state/{card_id}")
def fsrs_state(card_id: str, user: UserModel = Depends(get_current_user)):
    return ok(store.fsrs_get(user, card_id))


@router.post("/fsrs/review")
def fsrs_review(body: dict[str, Any] = Body(...), user: UserModel = Depends(get_current_user)):
    return ok(store.fsrs_review(user, body))


@router.post("/fsrs/undo")
def fsrs_undo(body: dict[str, Any] | None = Body(default=None), user: UserModel = Depends(get_current_user)):
    return ok(store.fsrs_undo(user, body or {}))


@router.get("/fsrs/history")
def fsrs_history(card_id: str = Query(""), user: UserModel = Depends(get_current_user)):
    return ok(store.fsrs_history(user, card_id))