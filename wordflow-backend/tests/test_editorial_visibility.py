"""Draft/published boundary for the reader-facing scene API (S-02).

A draft scene must stay invisible to ordinary accounts until a reviewer publishes
it, and only the published release may answer search and detail requests. Runs on
SQLite and on CloudBase; every row created here is removed in teardown.
"""
from __future__ import annotations

import uuid

import pytest
from fastapi.testclient import TestClient
from sqlalchemy import text

PASSWORD = "QaEd!2026scene"
DEVICE = {
    "device_id": "qa-ed-device",
    "device_name": "pytest",
    "platform": "windows",
    "app_version": "1.3.0",
}


@pytest.fixture(scope="module")
def client():
    from app.main import app

    with TestClient(app) as c:
        yield c


def _register(client, prefix: str) -> dict:
    name = f"{prefix}_{uuid.uuid4().hex[:8]}"
    resp = client.post(
        "/api/v1/auth/register",
        json={"username": name, "password": PASSWORD, "device": DEVICE},
    )
    assert resp.status_code == 200, resp.text
    data = resp.json()["data"]
    return {
        "name": name,
        "id": data["user"]["id"],
        "auth": {"Authorization": f"Bearer {data['access_token']}"},
    }


def _set_role(user_id: str, role: str) -> None:
    from app.database.session import engine

    with engine.begin() as conn:
        conn.execute(text("update users set role = :r where id = :u"), {"r": role, "u": user_id})


def _purge(user_id: str) -> None:
    from app.database.session import engine

    for table in ("user_devices", "auth_sessions", "user_profiles", "user_settings", "login_logs"):
        with engine.begin() as conn:
            conn.execute(text(f'delete from "{table}" where user_id = :u'), {"u": user_id})
    with engine.begin() as conn:
        conn.execute(text("delete from users where id = :u"), {"u": user_id})


def _content(suffix: str) -> dict:
    phrase = f"qa check {suffix}"
    return {
        "target": "qa",
        "phrase": phrase,
        "meaning": "质检口令",
        "scene": "自动化验收场景",
        "first": f"The {phrase} starts here now.",
        "firstZh": "质检验收从这里开始。",
        "second": f"We rerun the {phrase} tomorrow.",
        "secondZh": "我们明天再跑一次质检验收。",
        "tip": "验收示例",
    }


def test_draft_is_invisible_until_published(client):
    from app.database.session import engine

    suffix = uuid.uuid4().hex[:6]
    author = _register(client, "qa_ed_author")
    reviewer = _register(client, "qa_ed_reviewer")
    student = _register(client, "qa_ed_student")
    scene_id = None
    try:
        _set_role(author["id"], "content_editor")
        _set_role(reviewer["id"], "reviewer")

        body = _content(suffix)
        created = client.post("/api/v1/admin/scenes", headers=author["auth"], json={"content": body})
        assert created.status_code == 200, created.text
        scene = created.json()["data"]
        scene_id = scene["id"]
        assert scene["status"] == "draft" and scene["published_version"] == 0

        # Ordinary account: no draft in search, no draft detail, no editorial list.
        hidden = client.get("/api/v1/scenes", headers=student["auth"], params={"q": body["phrase"]})
        assert hidden.status_code == 200
        assert hidden.json()["data"]["total"] == 0
        assert client.get(f"/api/v1/scenes/{scene_id}", headers=student["auth"]).status_code == 404
        assert client.get("/api/v1/admin/scenes", headers=student["auth"]).status_code == 403

        revision = scene["revision"]
        submitted = client.post(
            f"/api/v1/admin/scenes/{scene_id}/submit",
            headers=author["auth"],
            json={"revision": revision},
        )
        assert submitted.status_code == 200, submitted.text
        revision = submitted.json()["data"]["revision"]

        # Still invisible while it sits in review.
        assert client.get(
            "/api/v1/scenes", headers=student["auth"], params={"q": body["phrase"]}
        ).json()["data"]["total"] == 0

        approved = client.post(
            f"/api/v1/admin/scenes/{scene_id}/approve",
            headers=reviewer["auth"],
            json={"revision": revision},
        )
        assert approved.status_code == 200, approved.text
        revision = approved.json()["data"]["revision"]

        published = client.post(
            f"/api/v1/admin/scenes/{scene_id}/publish",
            headers=reviewer["auth"],
            json={"revision": revision},
        )
        assert published.status_code == 200, published.text
        assert published.json()["data"]["status"] == "published"
        assert published.json()["data"]["published_version"] == 1

        visible = client.get("/api/v1/scenes", headers=student["auth"], params={"q": body["phrase"]})
        assert visible.status_code == 200
        assert visible.json()["data"]["total"] == 1
        detail = client.get(f"/api/v1/scenes/{scene_id}", headers=student["auth"])
        assert detail.status_code == 200 and detail.json()["data"]["version"] == 1
    finally:
        if scene_id is not None:
            with engine.begin() as conn:
                conn.execute(text("delete from editorial_scene_audit where scene_id = :s"), {"s": scene_id})
                conn.execute(text("delete from editorial_releases where scene_id = :s"), {"s": scene_id})
                conn.execute(text("delete from editorial_scenes where id = :s"), {"s": scene_id})
        for record in (author, reviewer, student):
            _purge(record["id"])
