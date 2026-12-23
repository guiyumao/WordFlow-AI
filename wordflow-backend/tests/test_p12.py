"""P12 contextual media: sentence-level binding, review/license gates, 4-stage learner API."""
from __future__ import annotations

import io
import json
import uuid
import wave
from pathlib import Path

import pytest
from fastapi.testclient import TestClient
from PIL import Image
from sqlalchemy import text

PASSWORD = "QaP12!2026media"
DEVICE = {"device_id": "qa-p12-device", "device_name": "pytest-p12", "platform": "windows", "app_version": "1.0.0"}
STAGES = ("understand", "recall", "transfer", "review")


def png(color: tuple[int, int, int]) -> bytes:
    buf = io.BytesIO()
    Image.new("RGB", (64, 48), color).save(buf, format="PNG")
    return buf.getvalue()


def wav(freq: int = 440, ms: int = 300) -> bytes:
    buf = io.BytesIO()
    with wave.open(buf, "wb") as wf:
        wf.setnchannels(1)
        wf.setsampwidth(2)
        wf.setframerate(16000)
        frames = int(16000 * ms / 1000)
        wf.writeframes(b"\x00\x00" * frames)
    return buf.getvalue()


def stages(sentence1: str, sentence2: str, phrase1: str, phrase2: str) -> dict:
    return {
        "understand": {"sentence": sentence1, "translation": "强风把机场的风向袋吹了起来。", "answer": "强风",
                       "accepted_answers": ["大风"], "prompt": "理解：句中划线短语是什么意思？", "hint": "和风的大小有关。", "mask": phrase1},
        "recall": {"sentence": sentence2, "translation": "请先把 USB 线绕成圈再捆好。", "answer": phrase2,
                   "accepted_answers": [], "prompt": "回忆：根据释义写出目标短语。", "hint": "动词表示缠绕。", "mask": phrase2},
        "transfer": {"sentence": sentence2, "translation": "请先把 USB 线绕成圈再捆好。", "answer": phrase2,
                     "accepted_answers": [phrase2.lower()], "prompt": "迁移：补全句子。", "hint": "注意搭配 wind the cable。", "mask": phrase2},
        "review": {"sentence": sentence1, "translation": "强风把机场的风向袋吹了起来。", "answer": phrase1,
                   "accepted_answers": [phrase1.lower()], "prompt": "复盘：写出本场景目标短语。", "hint": "回看例句。", "mask": phrase1},
    }


@pytest.fixture(scope="module")
def client():
    from app.main import app

    with TestClient(app) as c:
        yield c


@pytest.fixture(autouse=True)
def isolated_store(tmp_path, monkeypatch):
    from app.core.config import settings

    monkeypatch.setattr(settings, "p12_data_dir", str(tmp_path / "p12_data"))


def register(client, prefix: str) -> dict:
    name = f"{prefix}_{uuid.uuid4().hex[:8]}"
    resp = client.post("/api/v1/auth/register", json={"username": name, "password": PASSWORD, "device": DEVICE})
    assert resp.status_code == 200, resp.text
    data = resp.json()["data"]
    return {"name": name, "id": data["user"]["id"], "headers": {"Authorization": f"Bearer {data['access_token']}"}}


def set_role(user_id: str, role: str) -> None:
    from app.database.session import engine

    with engine.begin() as conn:
        conn.execute(text("update users set role = :r where id = :u"), {"r": role, "u": user_id})


def purge(user_id: str) -> None:
    from app.database.session import engine

    for table in ("user_devices", "auth_sessions", "user_profiles", "user_settings", "login_logs"):
        with engine.begin() as conn:
            conn.execute(text(f'delete from "{table}" where user_id = :u'), {"u": user_id})
    with engine.begin() as conn:
        conn.execute(text("delete from users where id = :u"), {"u": user_id})


@pytest.fixture()
def actors(client):
    editor = register(client, "qa_p12_ed")
    reviewer = register(client, "qa_p12_rv")
    student = register(client, "qa_p12_st")
    set_role(editor["id"], "content_editor")
    set_role(reviewer["id"], "reviewer")
    yield {"editor": editor, "reviewer": reviewer, "student": student}
    for user in (editor, reviewer, student):
        purge(user["id"])


def data(resp):
    assert resp.status_code == 200, resp.text
    body = resp.json()
    assert body["code"] == 0, body
    return body["data"]


def upload(client, actor, name: str, content: bytes, *, title: str, alt: str = "测试替代文本", mime: str = "image/png",
           **extra):
    form = {
        "title": title, "origin": extra.pop("origin", "self_authored_test"), "alt_text": alt, "language": "en",
        "source": extra.pop("source", "local://p12/self-authored-test"),
        "author": extra.pop("author", "WordFlow P12 QA Fixture"),
        "license": extra.pop("license", "CC0-1.0"),
        "license_basis": extra.pop("license_basis", "项目自有测试素材；仅用于 P12 验收，非真实拍摄/录音。"),
        "attribution": extra.pop("attribution", "P12 QA Fixture"), "offline_ok": "true",
    }
    if "subtitles" in extra:
        form["subtitles"] = json.dumps(extra.pop("subtitles"), ensure_ascii=False)
    if "crop_preview" in extra:
        form["crop_preview"] = json.dumps(extra.pop("crop_preview"))
    if "asset_id" in extra:
        form["asset_id"] = extra.pop("asset_id")
    form.update({k: str(v) for k, v in extra.items() if v is not None})
    return client.post("/api/v1/p12/admin/assets", headers=actor["headers"], data=form,
                       files={"file": (name, content, mime)})


def upload_approved(client, actors, name, content, **kw):
    asset = data(upload(client, actors["editor"], name, content, **kw))
    aid, ver = asset["asset_id"], asset["current"]["version"]
    data(client.post(f"/api/v1/p12/admin/assets/{aid}/versions/{ver}/review", headers=actors["reviewer"]["headers"],
                     json={"decision": "approve", "note": "ok"}))
    return aid, ver


def create_scene(client, editor, scene_id: str, word: str, sense: str, stages_obj: dict) -> dict:
    return data(client.post("/api/v1/p12/admin/scenes", headers=editor["headers"], json={
        "scene_id": scene_id, "title": f"场景 {word} / {sense}", "word": word, "sense_id": sense,
        "meaning_zh": "测试释义", "stages": stages_obj,
    }))


def bind(client, editor, scene_id: str, revision: int, stage: str, role: str, aid: str, version: int, **kw):
    body = {"revision": revision, "stage": stage, "role": role, "asset_id": aid, "asset_version": version, **kw}
    return client.post(f"/api/v1/p12/admin/scenes/{scene_id}/bindings", headers=editor["headers"], json=body)


def submit_approve_publish(client, actors, scene_id: str) -> dict:
    scene = data(client.get(f"/api/v1/p12/admin/scenes/{scene_id}", headers=actors["editor"]["headers"]))
    scene = data(client.post(f"/api/v1/p12/admin/scenes/{scene_id}/submit", headers=actors["editor"]["headers"],
                             json={"revision": scene["revision"]}))
    scene = data(client.post(f"/api/v1/p12/admin/scenes/{scene_id}/approve", headers=actors["reviewer"]["headers"],
                             json={"revision": scene["revision"], "reason": "内容审核通过"}))
    return data(client.post(f"/api/v1/p12/admin/scenes/{scene_id}/publish", headers=actors["reviewer"]["headers"],
                            json={"revision": scene["revision"], "reason": "发布"}))

# ------------------------------------------------------------------ P12-01
def test_p12_01_same_word_different_senses_use_distinct_media(client, actors):
    wind_img, wind_ver = upload_approved(client, actors, "windsock.png", png((230, 40, 40)), title="强风风向袋",
                                         alt="被强风吹起的风向袋", crop_preview={"aspect": "1:1", "x": 50, "y": 50, "zoom": 1.2})
    coil_img, coil_ver = upload_approved(client, actors, "coil.png", png((30, 80, 220)), title="绕圈的 USB 线",
                                         alt="绕成圈并捆好的 USB 线")
    wind_audio, wind_audio_ver = upload_approved(client, actors, "wind.wav", wav(330), title="强风例句发音", mime="audio/wav",
                                                 alt="", source="local://p12/windows-sapi-test", license_basis="Windows 本机 SAPI 合成测试音频，仅用于验收。")
    strong_a = stages("A strong wind lifted the windsock at the airfield.", "A strong wind shook the windows.",
                      "strong wind", "strong wind")
    strong_b = stages("A strong wind closed the harbor.", "A strong wind bent the trees.", "strong wind", "strong wind")
    wind_usb_stages = stages("Please wind the USB cable into a loop before you tie it.", "Please wind the USB cable into a loop before you tie it.",
                             "wind the USB cable", "wind the USB cable")
    wind_usb_stages["understand"]["answer"] = "缠绕"
    wind_usb_stages["understand"]["accepted_answers"] = ["绕线"]
    create_scene(client, actors["editor"], "s-strong-wind", "strong wind", "wind_air_strong", strong_a)
    create_scene(client, actors["editor"], "s-wind-usb", "wind the USB cable", "wind_twist_cable", wind_usb_stages)

    sc = data(client.get("/api/v1/p12/admin/scenes/s-strong-wind", headers=actors["editor"]["headers"]))
    sc = data(bind(client, actors["editor"], "s-strong-wind", sc["revision"], "understand", "image", wind_img, wind_ver))
    sc = data(bind(client, actors["editor"], "s-strong-wind", sc["revision"], "understand", "audio", wind_audio, wind_audio_ver))
    sc = data(bind(client, actors["editor"], "s-strong-wind", sc["revision"], "recall", "image", wind_img, wind_ver))
    sc = data(bind(client, actors["editor"], "s-strong-wind", sc["revision"], "transfer", "image", wind_img, wind_ver))
    sc = data(bind(client, actors["editor"], "s-strong-wind", sc["revision"], "review", "image", wind_img, wind_ver))
    submit_approve_publish(client, actors, "s-strong-wind")

    other = data(client.get("/api/v1/p12/admin/scenes/s-wind-usb", headers=actors["editor"]["headers"]))
    bind(client, actors["editor"], "s-wind-usb", other["revision"], "understand", "image", coil_img, coil_ver)
    submit_approve_publish(client, actors, "s-wind-usb")

    listed = data(client.get("/api/v1/p12/learn/scenes", headers=actors["student"]["headers"]))
    assert {x["scene_id"] for x in listed["items"]} == {"s-strong-wind", "s-wind-usb"}
    assert {x["word"] for x in listed["items"]} == {"strong wind", "wind the USB cable"}
    locked_a = data(client.get("/api/v1/p12/learn/scenes/s-strong-wind", headers=actors["student"]["headers"]))
    locked_b = data(client.get("/api/v1/p12/learn/scenes/s-wind-usb", headers=actors["student"]["headers"]))
    assert wind_img not in json.dumps(locked_a) and coil_img not in locked_a["stages"][0]["masked_sentence"]
    assert "被强风吹起" not in json.dumps(locked_a, ensure_ascii=False)
    assert "____" in locked_a["stages"][0]["masked_sentence"]
    assert "被强风吹起" not in json.dumps(locked_b, ensure_ascii=False)
    manifest = data(client.get("/api/v1/p12/learn/scenes/s-strong-wind/offline-manifest", headers=actors["student"]["headers"]))
    assert {i["asset_id"] for i in manifest["items"]} == {wind_img, wind_audio}
    assert "被强风吹起" not in json.dumps(manifest, ensure_ascii=False) and "airfield" not in json.dumps(manifest, ensure_ascii=False)
    ans_a = data(client.post("/api/v1/p12/learn/scenes/s-strong-wind/answer", headers=actors["student"]["headers"],
                             json={"stage": "understand", "answer": "强风", "hint_used": False}))
    ans_b = data(client.post("/api/v1/p12/learn/scenes/s-wind-usb/answer", headers=actors["student"]["headers"],
                             json={"stage": "understand", "answer": "强风", "hint_used": False}))
    assert {m["asset_id"] for m in ans_a["media"] if m["role"] == "image"} == {wind_img}
    assert {m["asset_id"] for m in ans_b["media"] if m["role"] == "image"} == {coil_img}
    assert wind_img != coil_img
    audio = [m for m in ans_a["media"] if m["role"] == "audio"]
    assert audio and audio[0]["asset_id"] == wind_audio and audio[0]["offline_key"] == f"p12:{wind_audio}@{wind_audio_ver}"
    assert ans_a["correct"] is True and ans_b["correct"] is False


# ------------------------------------------------------------------ P12-02
def test_p12_02_same_phrase_different_sentences_bind_per_stage_and_content_change_requires_review(client, actors):
    img1, v1 = upload_approved(client, actors, "one.png", png((10, 160, 60)), title="资源一", alt="第一张测试图")
    img2, v2 = upload_approved(client, actors, "two.png", png((200, 120, 10)), title="资源二", alt="第二张测试图")
    create_scene(client, actors["editor"], "s-per-stage", "wind the USB cable", "wind_twist_cable",
                 stages("Please wind the USB cable into a loop before you tie it.", "We wind the USB cable tightly for travel.",
                        "wind the USB cable", "wind the USB cable"))
    sc = data(client.get("/api/v1/p12/admin/scenes/s-per-stage", headers=actors["editor"]["headers"]))
    sc = data(bind(client, actors["editor"], "s-per-stage", sc["revision"], "understand", "image", img1, v1))
    sc = data(bind(client, actors["editor"], "s-per-stage", sc["revision"], "recall", "image", img2, v2))
    assert sc["bindings"][0]["sentence_fp"] != sc["bindings"][1]["sentence_fp"]
    released = submit_approve_publish(client, actors, "s-per-stage")
    assert released["active_version"] == 1
    ans1 = data(client.post("/api/v1/p12/learn/scenes/s-per-stage/answer", headers=actors["student"]["headers"],
                            json={"stage": "understand", "answer": "wind the USB cable", "hint_used": True}))
    ans2 = data(client.post("/api/v1/p12/learn/scenes/s-per-stage/answer", headers=actors["student"]["headers"],
                            json={"stage": "recall", "answer": "wind the USB cable", "hint_used": False}))
    assert [m["asset_id"] for m in ans1["media"]] == [img1]
    assert [m["asset_id"] for m in ans2["media"]] == [img2]
    assert ans1["graded_with_hint"] is True and ans2["graded_with_hint"] is False
    assert "未接入并验证声学模型" in ans1["score_policy"]["note"] and ans1["score_policy"]["acoustic_score"] is None

    sc = data(client.get("/api/v1/p12/admin/scenes/s-per-stage", headers=actors["editor"]["headers"]))
    # Edit the sentence of stage 2 only: old media binding must be flagged and publishing blocked.
    new_stages = stages("Please wind the USB cable into a loop before you tie it.", "She helped him wind the USB cable around the spool.",
                        "wind the USB cable", "wind the USB cable")
    sc = data(client.patch("/api/v1/p12/admin/scenes/s-per-stage", headers=actors["editor"]["headers"],
                           json={"revision": sc["revision"], "stages": new_stages}))
    assert sc["status"] == "draft" and sc["active_version"] == 1
    bad = [b for b in sc["bindings"] if b["_state"]["state"] == "sentence_changed"]
    assert len(bad) == 1 and bad[0]["stage"] == "recall"
    sc = data(client.post("/api/v1/p12/admin/scenes/s-per-stage/submit", headers=actors["editor"]["headers"], json={"revision": sc["revision"]}))
    sc = data(client.post("/api/v1/p12/admin/scenes/s-per-stage/approve", headers=actors["reviewer"]["headers"],
                          json={"revision": sc["revision"], "reason": "ok"}))
    blocked = client.post("/api/v1/p12/admin/scenes/s-per-stage/publish", headers=actors["reviewer"]["headers"],
                          json={"revision": sc["revision"], "reason": "attempt"})
    assert blocked.status_code == 422 and "sentence_changed_re_review_required" in blocked.json()["message"]
    # old published release stays visible while draft is blocked
    locked = data(client.get("/api/v1/p12/learn/scenes/s-per-stage", headers=actors["student"]["headers"]))
    assert locked["version"] == 1

    # Remove stale binding, bind the second resource to the new sentence, publish v2, then diff.
    sc = data(client.get("/api/v1/p12/admin/scenes/s-per-stage", headers=actors["editor"]["headers"]))
    stale = next(b for b in sc["bindings"] if b["stage"] == "recall")
    sc = data(client.delete(f"/api/v1/p12/admin/scenes/s-per-stage/bindings/{stale['binding_id']}?revision={sc['revision']}",
                            headers=actors["editor"]["headers"]))
    sc = data(bind(client, actors["editor"], "s-per-stage", sc["revision"], "recall", "image", img2, v2))
    released2 = submit_approve_publish(client, actors, "s-per-stage")
    assert released2["active_version"] == 2
    diff = data(client.get("/api/v1/p12/admin/scenes/s-per-stage/diff?from=1&to=2", headers=actors["reviewer"]["headers"]))
    fields = {c["field"] for c in diff["changes"]}
    assert "stages.recall.sentence" in fields and "bindings" in fields


# ------------------------------------------------------------------ P12-03
def test_p12_03_admin_upload_review_publish_version_rollback_unpublish_and_license_revoke(client, actors):
    raw1 = png((240, 200, 20))
    raw2 = png((20, 200, 210))
    asset_id = "a-lifecycle"
    a1 = data(upload(client, actors["editor"], "v1.png", raw1, title="生命周期测试图", asset_id=asset_id, alt="黄色方块"))
    assert a1["current"]["version"] == 1 and a1["current"]["review_status"] == "pending"
    # Unapproved media cannot be bound.
    create_scene(client, actors["editor"], "s-life", "wind the USB cable", "wind_twist_cable",
                 stages("Please wind the USB cable into a loop before you tie it.", "Please wind the USB cable into a loop before you tie it.",
                        "wind the USB cable", "wind the USB cable"))
    sc = data(client.get("/api/v1/p12/admin/scenes/s-life", headers=actors["editor"]["headers"]))
    denied = bind(client, actors["editor"], "s-life", sc["revision"], "understand", "image", asset_id, 1)
    assert denied.status_code == 409 and "未通过审核" in denied.json()["message"]
    data(client.post(f"/api/v1/p12/admin/assets/{asset_id}/versions/1/review", headers=actors["reviewer"]["headers"],
                     json={"decision": "approve", "note": "ok v1"}))
    sc = data(bind(client, actors["editor"], "s-life", sc["revision"], "understand", "image", asset_id, 1))
    rel1 = submit_approve_publish(client, actors, "s-life")
    assert rel1["active_version"] == 1

    # Replace with v2: v2 needs a fresh review; v1 bytes stay intact for rollback.
    replaced = data(client.post(f"/api/v1/p12/admin/assets/{asset_id}/replace", headers=actors["editor"]["headers"],
                                data={"alt_text": "青色方块", "license": "CC0-1.0"},
                                files={"file": ("v2.png", raw2, "image/png")}))
    assert replaced["current_version"] == 2 and replaced["current"]["review_status"] == "pending"
    assert replaced["versions"][0]["review_status"] == "approved"
    data(client.post(f"/api/v1/p12/admin/assets/{asset_id}/versions/2/review", headers=actors["reviewer"]["headers"],
                     json={"decision": "approve", "note": "ok v2"}))
    sc = data(client.get("/api/v1/p12/admin/scenes/s-life", headers=actors["editor"]["headers"]))
    sc = data(client.patch("/api/v1/p12/admin/scenes/s-life", headers=actors["editor"]["headers"],
                           json={"revision": sc["revision"], "title": "生命周期测试场景 v2"}))
    stale = sc["bindings"][0]
    sc = data(client.delete(f"/api/v1/p12/admin/scenes/s-life/bindings/{stale['binding_id']}?revision={sc['revision']}",
                            headers=actors["editor"]["headers"]))
    sc = data(bind(client, actors["editor"], "s-life", sc["revision"], "understand", "image", asset_id, 2))
    rel2 = submit_approve_publish(client, actors, "s-life")
    assert rel2["active_version"] == 2
    versions = data(client.get("/api/v1/p12/admin/scenes/s-life/versions", headers=actors["reviewer"]["headers"]))
    assert [v["version"] for v in versions["items"]] == [2, 1] and versions["items"][0]["active"] is True
    diff = data(client.get("/api/v1/p12/admin/scenes/s-life/diff?from=1&to=2", headers=actors["reviewer"]["headers"]))
    assert any(c["field"] == "title" for c in diff["changes"])

    # Rollback to v1 succeeds and creates immutable release v3 restored_from=v1.
    rolled = data(client.post("/api/v1/p12/admin/scenes/s-life/rollback/1", headers=actors["reviewer"]["headers"],
                              json={"revision": rel2["revision"], "reason": "回滚到 v1"}))
    assert rolled["active_version"] == 3 and rolled["releases"][-1]["restored_from"] == 1
    assert rolled["bindings"][0]["asset_version"] == 1
    locked = data(client.get("/api/v1/p12/learn/scenes/s-life", headers=actors["student"]["headers"]))
    assert locked["version"] == 3 and locked["title"] == "场景 wind the USB cable / wind_twist_cable"

    # Unpublish hides the scene from learners.
    rolled = data(client.post("/api/v1/p12/admin/scenes/s-life/unpublish", headers=actors["reviewer"]["headers"],
                              json={"revision": rolled["revision"], "reason": "下架验收"}))
    assert rolled["active_version"] is None and rolled["status"] == "unpublished"
    assert data(client.get("/api/v1/p12/learn/scenes", headers=actors["student"]["headers"]))["total"] == 0
    assert client.get("/api/v1/p12/learn/scenes/s-life", headers=actors["student"]["headers"]).status_code == 404

    # Re-rollback to v2 (restores published state, new release v4), then revoke the asset license.
    restored = data(client.post("/api/v1/p12/admin/scenes/s-life/rollback/2", headers=actors["reviewer"]["headers"],
                                json={"reason": "恢复 v2"}))
    assert restored["active_version"] == 4
    data(client.post(f"/api/v1/p12/admin/assets/{asset_id}/revoke-license", headers=actors["reviewer"]["headers"],
                     json={"reason": "授权方撤回许可"}))
    # Learner now falls back to text instead of showing the revoked media, and file serving is blocked.
    ans = data(client.post("/api/v1/p12/learn/scenes/s-life/answer", headers=actors["student"]["headers"],
                           json={"stage": "understand", "answer": "wind the USB cable", "hint_used": False}))
    assert ans["media"] == [] and ans["fallback"]["image"] == "text_only"
    assert any(u["reason"] == "license_revoked" for u in ans["unavailable_media"])
    f = client.get(f"/api/v1/p12/assets/{asset_id}/versions/1/file", headers=actors["student"]["headers"])
    assert f.status_code == 409
    # Rollback to any release that references the revoked asset must be rejected and audited.
    blocked = client.post("/api/v1/p12/admin/scenes/s-life/rollback/1", headers=actors["reviewer"]["headers"],
                          json={"reason": "试图回滚"} )
    assert blocked.status_code == 409 and "license_revoked" in blocked.json()["message"]
    detail = data(client.get("/api/v1/p12/admin/scenes/s-life", headers=actors["reviewer"]["headers"]))
    assert any(a["action"] == "scene_rollback_blocked" for a in detail["audit"])


# ------------------------------------------------------------------ validation & upload guards
def test_p12_upload_and_review_reject_bad_files_and_missing_license(client, actors):
    fake = client.post("/api/v1/p12/admin/assets", headers=actors["editor"]["headers"],
                       data={"title": "假图片", "origin": "existing_licensed"},
                       files={"file": ("fake.jpg", b"<html><script>alert(1)</script></html>", "image/jpeg")})
    assert fake.status_code == 422
    mismatch = upload(client, actors["editor"], "x.png", png((1, 2, 3)), title="类型不一致", declared_type="video")
    assert mismatch.status_code == 422 and "不一致" in mismatch.json()["message"]
    broken_audio = upload(client, actors["editor"], "bad.wav", b"RIFF" + b"0" * 100, title="损坏音频", mime="audio/wav", alt="")
    assert broken_audio.status_code == 422
    missing = data(upload(client, actors["editor"], "nolicense.png", png((9, 9, 9)), title="缺许可", alt="缺许可图",
                          source="", author="", license="", license_basis=""))
    aid, ver = missing["asset_id"], missing["current"]["version"]
    r = client.post(f"/api/v1/p12/admin/assets/{aid}/versions/{ver}/review", headers=actors["reviewer"]["headers"],
                    json={"decision": "approve", "note": "try"})
    assert r.status_code == 422 and "missing_license" in r.json()["message"]
    # Missing alt text also blocks approval of an image.
    noalt = data(upload(client, actors["editor"], "noalt.png", png((8, 8, 8)), title="缺替代文本", alt=""))
    r = client.post(f"/api/v1/p12/admin/assets/{noalt['asset_id']}/versions/1/review", headers=actors["reviewer"]["headers"],
                    json={"decision": "approve", "note": "try"})
    assert r.status_code == 422 and "missing_alt_text" in r.json()["message"]
    # Editor cannot review or publish (role boundary).
    some = data(upload(client, actors["editor"], "role.png", png((7, 7, 7)), title="角色边界", alt="角色边界图"))
    assert client.post(f"/api/v1/p12/admin/assets/{some['asset_id']}/versions/1/review", headers=actors["editor"]["headers"],
                       json={"decision": "approve", "note": "self"}).status_code == 403
    assert client.get("/api/v1/p12/admin/assets", headers=actors["student"]["headers"]).status_code == 403


# ------------------------------------------------------------------ P12-04 / corrupt audio / fallback / records
def test_p12_04_answer_hides_then_reveals_and_corrupt_audio_falls_back(client, actors):
    img, iv = upload_approved(client, actors, "img.png", png((90, 20, 160)), title="语境图", alt="隐藏的替代文本")
    audio, av = upload_approved(client, actors, "audio.wav", wav(550), title="例句音频", mime="audio/wav", alt="",
                                source="local://p12/windows-sapi-test", license_basis="本机 SAPI 测试音频", subtitles=[{"start_ms": 0, "end_ms": 300, "text": "secret subtitle"}])
    create_scene(client, actors["editor"], "s-p12-04", "strong wind", "wind_air_strong",
                 stages("A strong wind lifted the windsock at the airfield.", "A strong wind shook the windows.",
                        "strong wind", "strong wind"))
    sc = data(client.get("/api/v1/p12/admin/scenes/s-p12-04", headers=actors["editor"]["headers"]))
    sc = data(bind(client, actors["editor"], "s-p12-04", sc["revision"], "understand", "image", img, iv))
    sc = data(bind(client, actors["editor"], "s-p12-04", sc["revision"], "understand", "audio", audio, av))
    submit_approve_publish(client, actors, "s-p12-04")

    locked = data(client.get("/api/v1/p12/learn/scenes/s-p12-04", headers=actors["student"]["headers"]))
    blob = json.dumps(locked, ensure_ascii=False)
    for secret in (img, audio, "隐藏的替代文本", "secret subtitle", "强风把", "/api/v1/p12/assets"):
        assert secret not in blob, secret
    assert "____" in locked["stages"][0]["masked_sentence"]
    hint = data(client.get("/api/v1/p12/learn/scenes/s-p12-04/hint?stage=understand", headers=actors["student"]["headers"]))
    assert hint["hint"] and "airfield" not in json.dumps(hint)
    # Hint used is recorded honestly even when correct.
    ans = data(client.post("/api/v1/p12/learn/scenes/s-p12-04/answer", headers=actors["student"]["headers"],
                           json={"stage": "understand", "answer": "强风", "hint_used": True}))
    assert ans["correct"] is True and ans["graded_with_hint"] is True and ans["hint_used"] is True
    assert ans["full_sentence"].endswith("airfield.") and ans["translation"]
    assert {m["role"] for m in ans["media"]} == {"image", "audio"}
    assert all(m["url"].startswith("/api/v1/p12/assets/") for m in ans["media"])
    img_media = next(m for m in ans["media"] if m["role"] == "image")
    assert img_media["alt_text"] == "隐藏的替代文本" and img_media["author"] == "WordFlow P12 QA Fixture" and img_media["license"] == "CC0-1.0"
    # Both files serve to logged-in students bound to published release.
    f = client.get(img_media["url"], headers=actors["student"]["headers"])
    assert f.status_code == 200 and f.content == png((90, 20, 160)) and f.headers["x-asset-sha256"] == img_media["sha256"]
    # Another student not logged in gets 401.
    assert client.get(img_media["url"]).status_code == 401

    # Corrupt the audio file on disk after publish: answer still reveals text, audio marked unavailable, file route blocks.
    from app.services.p12 import store
    from app.core.config import settings
    root = Path(settings.p12_data_dir)
    lib = json.loads((root / "library.json").read_text(encoding="utf-8"))
    ver = next(v for v in lib["assets"][audio]["versions"] if int(v["version"]) == av)
    path = root / "files" / audio / f"v{av}.{ver['ext']}"
    path.write_bytes(b"not-a-wave-file-anymore")
    f2 = client.get(f"/api/v1/p12/assets/{audio}/versions/{av}/file", headers=actors["student"]["headers"])
    assert f2.status_code == 409
    ans2 = data(client.post("/api/v1/p12/learn/scenes/s-p12-04/answer", headers=actors["student"]["headers"],
                            json={"stage": "understand", "answer": "strong wind", "hint_used": False}))
    assert ans2["correct"] is False
    assert [m["role"] for m in ans2["media"]] == ["image"]
    assert ans2["fallback"]["audio"] == "browser_tts_then_text"
    assert any(u["reason"].startswith("checksum_mismatch") or u["reason"] == "corrupt" or "corrupt" in u["reason"] for u in ans2["unavailable_media"])

    # Shared backend records allow Web/Android cross-check; acoustic score always null.
    rec = data(client.get("/api/v1/p12/learn/records?scene_id=s-p12-04", headers=actors["student"]["headers"]))
    assert rec["summary"]["understand"]["attempts"] == 2 and rec["summary"]["understand"]["hint_used"] == 1
    assert rec["acoustic_score"] is None
    # Another user cannot see this student's records.
    other = register(client, "qa_p12_other")
    try:
        rec2 = data(client.get("/api/v1/p12/learn/records?scene_id=s-p12-04", headers=other["headers"]))
        assert rec2["records"] == []
    finally:
        purge(other["id"])


# ------------------------------------------------------------------ video & generated-media gate
def test_p12_video_clip_binding_metadata_and_generated_media_policy(client, actors):
    here = Path(__file__).resolve().parents[2]
    clip = here / "docs" / "acceptance" / "P12" / "test-media" / "existing-licensed-tos_abort.mp4"
    if not clip.exists():
        pytest.skip("licensed test clip not prepared")
    asset = data(upload(client, actors["editor"], "tos_abort.mp4", clip.read_bytes(), title="Tears of Steel 测试片段",
                        alt="", mime="video/mp4", origin="existing_licensed", duration_ms=5600,
                        source="https://commons.wikimedia.org/wiki/File:Tears_of_Steel_1080p.webm",
                        author="Blender Foundation", license="CC BY 3.0", attribution="Tears of Steel © Blender Foundation, CC BY 3.0",
                        license_basis="app/src/main/assets/clips/clips.json 记录：CC BY 3.0，语言学习片段，署名见片尾与关于页",
                        subtitles=[{"start_ms": 0, "end_ms": 1000, "text": "Memory overwrite, 90%."},
                                   {"start_ms": 2000, "end_ms": 4000, "text": "Captain! We have to abort!"}]))
    aid, ver = asset["asset_id"], asset["current"]["version"]
    data(client.post(f"/api/v1/p12/admin/assets/{aid}/versions/{ver}/review", headers=actors["reviewer"]["headers"],
                     json={"decision": "approve", "note": "licensed clip verified"}))
    st = stages("Captain! We have to abort!", "Memory overwrite, 90%.", "abort", "abort")
    st["understand"]["translation"] = "舰长！我们必须中止！"
    st["transfer"]["translation"] = "舰长！我们必须中止！"
    create_scene(client, actors["editor"], "s-video", "abort", "abort_stop", st)
    sc = data(client.get("/api/v1/p12/admin/scenes/s-video", headers=actors["editor"]["headers"]))
    bad_time = bind(client, actors["editor"], "s-video", sc["revision"], "understand", "video", aid, ver, start_ms=3000, end_ms=9000)
    assert bad_time.status_code == 422 and "超出" in bad_time.json()["message"]
    sc = data(bind(client, actors["editor"], "s-video", sc["revision"], "understand", "video", aid, ver, start_ms=2000, end_ms=4000))
    submit_approve_publish(client, actors, "s-video")
    ans = data(client.post("/api/v1/p12/learn/scenes/s-video/answer", headers=actors["student"]["headers"],
                           json={"stage": "understand", "answer": "中止", "hint_used": False}))
    vids = [m for m in ans["media"] if m["role"] == "video"]
    assert len(vids) == 1 and vids[0]["start_ms"] == 2000 and vids[0]["end_ms"] == 4000
    assert len(vids[0]["subtitles"]) == 2 and vids[0]["is_test_asset"] is False and vids[0]["license"] == "CC BY 3.0"
    assert vids[0]["source"].startswith("https://commons.wikimedia.org/")
    f = client.get(vids[0]["url"], headers=actors["student"]["headers"])
    assert f.status_code == 200 and f.content[4:8] == b"ftyp" and f.headers["content-type"] == "video/mp4"

    # model_generated upload must carry generation license note before approval.
    gen = data(upload(client, actors["editor"], "gen.png", png((250, 0, 250)), title="AI 测试图", alt="AI 测试图",
                      origin="model_generated", source="local://p12/model-replay", author="WordFlow P12 test replay",
                      license="INTERNAL_TEST_ONLY", license_basis="未说明"))
    r = client.post(f"/api/v1/p12/admin/assets/{gen['asset_id']}/versions/1/review", headers=actors["reviewer"]["headers"],
                    json={"decision": "approve", "note": "try"})
    assert r.status_code == 422 and "generation_license_note" in r.json()["message"]
    # Even when approved, origin stays separately recorded and marked as non-existing-licensed.
    data(client.patch(f"/api/v1/p12/admin/assets/{gen['asset_id']}/versions/1", headers=actors["editor"]["headers"],
                      json={"license_basis": "本机测试回放中由测试夹具生成，非公开模型调用；仅用于 P12 验收"}))
    approved = data(client.post(f"/api/v1/p12/admin/assets/{gen['asset_id']}/versions/1/review", headers=actors["reviewer"]["headers"],
                                json={"decision": "approve", "note": "ok"}))
    assert approved["current"]["origin"] == "model_generated" and approved["current"]["is_test_asset"] is False
