"""P13 exam/reading/writing/speaking: imports, hand scoring, recovery, versions, access control."""
from __future__ import annotations

import io
import json
import uuid

import pytest
from fastapi.testclient import TestClient
from sqlalchemy import text

PASSWORD = "QaP13!2026exam"
DEVICE = {"device_id": "qa-p13-device", "device_name": "pytest-p13", "platform": "windows", "app_version": "1.0.0"}
PASSAGE1 = "Wind power is a renewable source of energy. It can reduce carbon emissions in cities."
PASSAGE2 = "Many countries now invest in wind infrastructure. However, wind supply changes with weather."
RAW_TEXT = """Wind power is a renewable source of energy. It can reduce carbon emissions in cities.
Many countries now invest in wind infrastructure. However, wind supply changes with weather.

1. What is the main idea of the passage?
A. Wind power is renewable but variable.
B. Wind power is impossible to use.
C. Cities should ban wind power.
D. Weather never affects wind supply.
Answer: A
Explanation: The passage says wind power is renewable and its supply changes with weather.

2. Why do countries invest in wind infrastructure?
A. To increase carbon emissions.
B. To use a renewable energy source.
C. To stop all city traffic.
D. To remove weather from cities.
Answer: B
Explanation: The first paragraph states that wind power is a renewable source.
"""


@pytest.fixture(scope="module")
def client():
    from app.main import app
    with TestClient(app) as c:
        yield c


@pytest.fixture(autouse=True)
def isolated_store(tmp_path, monkeypatch):
    from app.core.config import settings
    monkeypatch.setattr(settings, "p13_data_dir", str(tmp_path / "p13_data"))
    monkeypatch.setattr(settings, "p13_ai_mode", "mock")


def register(client, prefix: str) -> dict:
    name = f"{prefix}_{uuid.uuid4().hex[:8]}"
    resp = client.post("/api/v1/auth/register", json={"username": name, "password": PASSWORD, "device": DEVICE})
    assert resp.status_code == 200, resp.text
    d = resp.json()["data"]
    return {"name": name, "id": d["user"]["id"], "headers": {"Authorization": f"Bearer {d['access_token']}"}}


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
    editor, reviewer, student, other = (register(client, p) for p in ("qa_p13_ed", "qa_p13_rv", "qa_p13_st", "qa_p13_ot"))
    set_role(editor["id"], "content_editor")
    set_role(reviewer["id"], "reviewer")
    yield {"editor": editor, "reviewer": reviewer, "student": student, "other": other}
    for u in (editor, reviewer, student, other):
        purge(u["id"])


def data(resp):
    assert resp.status_code == 200, resp.text
    body = resp.json()
    assert body["code"] == 0, body
    return body["data"]


def q(qid="q1", qtype="single_choice", ans="A", score=2.0, **extra):
    base = {"id": qid, "type": qtype, "stem": f"Question {qid}?",
            "options": [{"key": "A", "text": "Alpha"}, {"key": "B", "text": "Beta"}, {"key": "C", "text": "Gamma"},
                        {"key": "D", "text": "Delta"}], "correct_answer": ans, "score": score,
            "knowledge_point": "reading.detail", "difficulty": 2, "explanation": "Because the passage says so.",
            "answer_status": "verified", "explanation_status": "verified"}
    base.update(extra)
    return base


def private_paper(client, user, *, questions=None, title="Original Private Paper", passage=True, duration_min=30):
    qs = questions or [q("q1", "single_choice", "A", 2.0), q("q2", "single_choice", "B", 2.0)]
    sec = {"type": "READING", "title": "Reading Part", "questions": qs}
    if passage:
        sec["passage"] = {"title": "Wind", "paragraphs": [PASSAGE1, PASSAGE2]}
    payload = {"title": title, "system_id": "CET4", "duration_min": duration_min, "sections": [sec]}
    return data(client.post("/api/v1/p13/papers", headers=user["headers"], json={"visibility": "private", "content": payload}))


def public_paper(client, actors, *, questions=None, title="Original Public Paper", passage=True, source_type="ORIGINAL_MOCK",
                 license_status="SELF_AUTHORED", authorization_note="", publish=True):
    qs = questions or [q("q1", "single_choice", "A", 2.0), q("q2", "single_choice", "B", 2.0)]
    sec = {"type": "READING", "title": "Reading Part", "questions": qs}
    if passage:
        sec["passage"] = {"title": "Wind", "paragraphs": [PASSAGE1, PASSAGE2]}
    payload = {"title": title, "system_id": "KAOYAN_1", "duration_min": 20, "source_type": source_type,
               "license_status": license_status, "source_note": "WordFlow P13 self-authored fixture",
               "authorization_note": authorization_note, "sections": [sec]}
    p = data(client.post("/api/v1/p13/papers", headers=actors["editor"]["headers"],
                         json={"visibility": "public", "content": payload}))
    data(client.post(f"/api/v1/p13/papers/{p['id']}/submit", headers=actors["editor"]["headers"]))
    p = data(client.post(f"/api/v1/p13/papers/{p['id']}/review", headers=actors["reviewer"]["headers"],
                         json={"decision": "approve"}))
    if publish:
        p = data(client.post(f"/api/v1/p13/papers/{p['id']}/publish", headers=actors["reviewer"]["headers"]))
    return p


def start(client, user, paper_id, device="dev-a", **extra):
    return data(client.post("/api/v1/p13/attempts", headers=user["headers"],
                            json={"paper_id": paper_id, "device_id": device, **extra}))


def submit(client, user, attempt_id, device="dev-a", **extra):
    return data(client.post(f"/api/v1/p13/attempts/{attempt_id}/submit", headers=user["headers"],
                            json={"device_id": device, **extra}))


def build_test_paper_json():
    qs = [
        q("c1", "single_choice", "A", 2.0),
        q("c2", "single_choice", "B", 2.0),
        q("m1", "multi_choice", ["A", "C"], 3.0),
        q("f1", "fill_blank", ["wind", "renewable"], 4.0,
          blanks=[{"accepted": ["wind", "breeze"], "score": 1.5}, {"accepted": ["renewable"], "score": 2.5}]),
        q("s1", "short_answer", ["mitigate", "alleviate"], 2.0),
        q("u1", "single_choice", "", 3.0, answer_status="unverified"),
        q("sub1", "subjective", "", 5.0, answer_status="unverified"),
        q("c3", "single_choice", "C", 2.0),
        q("m2", "multi_choice", ["A", "B", "C"], 1.0),
    ]
    return {"title": "Hand-check Scoring Paper", "system_id": "CET4", "duration_min": 20,
            "sections": [{"type": "READING", "title": "Reading", "passage": {"title": "Wind", "paragraphs": [PASSAGE1, PASSAGE2]},
                          "questions": qs}]}


# ---------------------------------------------------------------------- P13-01
def test_p13_01_three_formats_preview_fix_duplicate_and_corrupt(client, actors):
    import fitz
    import docx
    from app.services.p13 import store
    student = actors["student"]
    source = {"title": "Imported Original Paper", "system_id": "CET4", "duration_min": 20,
              "sections": [{"type": "READING", "title": "Reading", "passage": {"title": "Wind", "paragraphs": [PASSAGE1, PASSAGE2]},
                            "questions": [q("q1", "single_choice", "A", 2.0), q("q2", "single_choice", "B", 2.0)]}]}
    raw_json = json.dumps(source, ensure_ascii=False).encode("utf-8")
    pdf = fitz.open()
    page = pdf.new_page()
    y = 40
    for line in RAW_TEXT.splitlines():
        page.insert_text((40, y), line, fontsize=9)
        y += 13
    raw_pdf = pdf.tobytes()
    pdf.close()
    doc = docx.Document()
    for line in RAW_TEXT.splitlines():
        if line.strip():
            doc.add_paragraph(line)
    buf = io.BytesIO()
    doc.save(buf)
    raw_docx = buf.getvalue()

    def preview(name, raw, **kw):
        form = {"system_id": "CET4", "year": "2026", "title": kw.get("title", "Imported"), "duration_min": "20"}
        return client.post("/api/v1/p13/imports/preview", headers=student["headers"], data=form,
                           files={"file": (name, raw, "application/octet-stream")})

    before = len(data(client.get("/api/v1/p13/papers", headers=student["headers"])))
    # JSON preview + correction + save
    pj = data(preview("paper.json", raw_json, title="Imported Original Paper"))
    assert pj["validation_summary"]["total"] == 2 and pj["validation_summary"]["with_answer"] == 2
    corrected = pj["content"]
    corrected["title"] = "Imported Original Paper (Corrected)"
    corrected["sections"][0]["questions"][0]["stem"] = "Corrected stem: what is the main idea?"
    corrected["sections"][0]["questions"][0]["answer_status"] = "verified"
    up = data(client.put(f"/api/v1/p13/imports/{pj['preview_id']}", headers=student["headers"], json={"content": corrected}))
    assert "Corrected stem" in up["content"]["sections"][0]["questions"][0]["stem"]
    saved = data(client.post(f"/api/v1/p13/imports/{pj['preview_id']}/confirm", headers=student["headers"],
                             json={"confirm_answers": True}))
    assert saved["visibility"] == "private" and saved["content"]["title"].endswith("(Corrected)")
    assert saved["content"]["sections"][0]["questions"][0]["answer_status"] == "practice_key"
    assert saved["content"]["sections"][0]["questions"][1]["answer_status"] == "practice_key"
    pid_json = saved["id"]

    # PDF preview, correction and save (distinct title to avoid duplicate)
    pp = data(preview("paper.pdf", raw_pdf, title="PDF Import P13"))
    assert pp["validation_summary"]["total"] == 2, pp
    assert pp["content"]["sections"][0]["questions"][0]["options"][0]["text"].startswith("Wind power is renewable")
    assert pp["content"]["sections"][0]["questions"][0]["correct_answer"] == "A"
    assert pp["content"]["sections"][0]["questions"][1]["correct_answer"] == "B"
    pp_content = pp["content"]
    pp_content["title"] = "PDF Import P13 Corrected"
    pp_content["sections"][0]["questions"][0]["explanation_status"] = "pending_review"
    data(client.put(f"/api/v1/p13/imports/{pp['preview_id']}", headers=student["headers"], json={"content": pp_content}))
    saved_pdf = data(client.post(f"/api/v1/p13/imports/{pp['preview_id']}/confirm", headers=student["headers"],
                                 json={"confirm_answers": True}))
    assert saved_pdf["content"]["title"] == "PDF Import P13 Corrected"

    # DOCX preview and save (with confirm_answers)
    pd = data(preview("paper.docx", raw_docx, title="DOCX Import P13"))
    assert pd["validation_summary"]["total"] == 2, pd
    assert pd["content"]["sections"][0]["questions"][0]["correct_answer"] == "A"
    saved_docx = data(client.post(f"/api/v1/p13/imports/{pd['preview_id']}/confirm", headers=student["headers"],
                                  json={"confirm_answers": True}))
    assert saved_docx["visibility"] == "private"
    assert saved_docx["content"]["sections"][0]["questions"][0]["answer_status"] == "practice_key"

    # Duplicate preview and duplicate confirm rejection (no extra paper)
    dup_preview = data(preview("paper.docx", raw_docx, title="DOCX Import P13"))
    assert dup_preview["duplicate_of"] in (pid_json, saved_pdf["id"], saved_docx["id"])
    resp = client.post(f"/api/v1/p13/imports/{dup_preview['preview_id']}/confirm", headers=student["headers"],
                       json={"confirm_answers": True})
    assert resp.status_code == 409 and "重复" in resp.json()["message"]
    after = len(data(client.get("/api/v1/p13/papers", headers=student["headers"])))
    assert after == before + 3

    # Corrupt/unsupported/oversized files: nothing saved
    for name, raw, code in (("broken.json", b"{bad json", 422), ("broken.pdf", b"%PDF-1.4 broken", 422),
                            ("broken.docx", b"PK\\x03\\x04 broken zip", 422), ("bad.txt", b"hello", 415)):
        r = preview(name, raw)
        assert r.status_code == code, (name, r.text)
    r = preview("huge.json", b"x" * (store.settings.p13_import_max_bytes + 1))
    assert r.status_code == 413
    # schema errors: answer key not in options; duplicate option; invalid evidence
    bad = {"title": "Bad", "sections": [{"title": "X", "questions": [
        q("x1", "single_choice", "Z", 2.0, options=[{"key": "A", "text": "a"}, {"key": "B", "text": "b"}])]}]}
    r = preview("bad-answer.json", json.dumps(bad).encode())
    assert r.status_code == 422 and "答案错位" in r.json()["message"]
    bad_opt = {"title": "Bad2", "sections": [{"title": "X", "questions": [
        q("x1", "single_choice", "A", 2.0, options=[{"key": "A", "text": "same"}, {"key": "B", "text": "Same"}])]}]}
    assert preview("bad-opt.json", json.dumps(bad_opt).encode()).status_code == 422
    bad_ev = {"title": "Bad3", "sections": [{"title": "X", "passage": {"paragraphs": [PASSAGE1]}, "questions": [
        q("x1", "single_choice", "A", 2.0, evidence={"paragraph": 5, "quote": "x"})]}]}
    assert preview("bad-ev.json", json.dumps(bad_ev).encode()).status_code == 422
    assert len(data(client.get("/api/v1/p13/papers", headers=student["headers"]))) == after
    # other student cannot see private imported paper
    assert client.get(f"/api/v1/p13/papers/{saved_docx['id']}", headers=actors["other"]["headers"]).status_code == 404


# ---------------------------------------------------------------------- P13-02
def test_p13_02_scoring_hand_calculable_all_patterns(client, actors):
    from app.services.p13 import store
    student = actors["student"]
    paper = data(client.post("/api/v1/p13/papers", headers=student["headers"],
                             json={"visibility": "private", "content": build_test_paper_json()}))
    attempt = start(client, student, paper["id"])
    answers = {"c1": "A", "c2": "A", "m1": ["A"], "f1": "breeze | wrong", "s1": " mitigate ",
               "u1": "B", "sub1": "My subjective response", "m2": ["A"]}
    # c3 intentionally unanswered
    res = submit(client, student, attempt["attempt_id"], answers=answers, elapsed_sec=42)
    r = res["result"]
    assert r["scoring_version"] == "p13-score-v1" and r["rounding"] == "half_up_2dp"
    # 2.00 + 0 + 3*1/2=1.50 + 1.50 + 2.00 + 0 + 0 + 0(unanswered) + 1*1/3=0.33 => 7.33
    assert r["score"] == 7.33, r
    assert r["auto_max_score"] == 16.0
    assert r["paper_total_score"] == 24.0
    assert (r["correct_count"], r["wrong_count"], r["partial_count"], r["unanswered_count"],
            r["pending_review_count"], r["subjective_ungraded_count"]) == (2, 1, 3, 1, 1, 1), r
    by = {x["question_id"]: x for x in r["questions"]}
    assert by["m1"]["awarded"] == 1.5 and by["m1"]["status"] == "partial"
    assert by["f1"]["awarded"] == 1.5 and by["f1"]["status"] == "partial"
    assert by["m2"]["awarded"] == 0.33 and by["m2"]["status"] == "partial"
    assert by["u1"]["status"] == "pending_review" and by["u1"]["is_correct"] is None
    assert by["sub1"]["status"] == "subjective_ungraded" and by["c3"]["status"] == "unanswered"

    # deterministic all-correct snapshot result 2+2+3+4+2+2+1 = 16.0? auto_max 16 excludes u1/sub1; correct
    order = [{"question_id": x["id"]} for x in build_test_paper_json()["sections"][0]["questions"]]
    snap = build_test_paper_json()
    snap["sections"][0]["questions"][5]["correct_answer"] = "B"
    snap["sections"][0]["questions"][5]["answer_status"] = "verified"
    # after fixing u1 auto_max grows by 3 to 19; all scorable answered correctly except subjective
    all_ok = {"c1": "A", "c2": "B", "m1": ["A", "C"], "f1": "wind|renewable", "s1": "alleviate",
              "u1": "B", "c3": "C", "m2": ["A", "B", "C"], "sub1": "essay"}
    r2 = store.score_snapshot(snap, order, all_ok)
    assert r2["score"] == 19.0 and r2["auto_max_score"] == 19.0 and r2["subjective_ungraded_count"] == 1
    all_wrong = {"c1": "B", "c2": "A", "m1": ["B"], "f1": "x|y", "s1": "wrong", "u1": "A", "c3": "A", "m2": ["D"]}
    r3 = store.score_snapshot(snap, order, all_wrong)
    assert r3["score"] == 0.0 and r3["wrong_count"] == 8 and r3["unanswered_count"] == 1

    # repeated submit is idempotent: one result, wrong-book not double counted
    wrong_before = data(client.get("/api/v1/p13/wrongbook", headers=student["headers"]))
    again = submit(client, student, attempt["attempt_id"], answers={"c1": "B"})
    assert again["already_submitted"] is True and again["result"]["score"] == 7.33
    wrong_after = data(client.get("/api/v1/p13/wrongbook", headers=student["headers"]))
    assert len(wrong_before) == len(wrong_after) == 4
    assert {w["question_id"] for w in wrong_after} == {"c2", "m1", "f1", "m2"}
    assert all(w["wrong_count"] == 1 for w in wrong_after)
    # missing key question u1 is pending, not wrong; unanswered c3 not wrong
    assert "u1" not in {w["question_id"] for w in wrong_after}
    assert "c3" not in {w["question_id"] for w in wrong_after}
    # review after submit reveals explanation/evidence; before submit it is hidden
    before = start(client, student, paper["id"])
    assert all("correct_answer" not in x for x in before["questions"])
    got = data(client.get(f"/api/v1/p13/attempts/{attempt['attempt_id']}", headers=student["headers"]))
    assert got["submitted"] and got["result"]["score"] == 7.33
    assert all("correct_answer" in x for x in got["questions"])


# ---------------------------------------------------------------------- P13-05 / P13-09 papers
def test_p13_05_version_pinning_new_attempt_uses_new_version(client, actors):
    editor, reviewer, student = actors["editor"], actors["reviewer"], actors["student"]
    p = public_paper(client, actors)
    a1 = start(client, student, p["id"], device="dev-a")
    assert a1["paper_version"] == 1 and a1["questions"][0]["id"] == "q1"
    r1 = submit(client, student, a1["attempt_id"], answers={"q1": "A", "q2": "B"})
    assert r1["result"]["score"] == 4.0 and r1["paper_version"] == 1

    # edit v1 -> v2 (answer B for q1) while published remains v1
    edit = data(client.patch(f"/api/v1/p13/papers/{p['id']}", headers=editor["headers"], json={
        "base_version": 1, "note": "change answer to B",
        "sections": [{"type": "READING", "title": "Reading Part", "passage": {"title": "Wind", "paragraphs": [PASSAGE1, PASSAGE2]},
                      "questions": [q("q1", "single_choice", "B", 2.0, stem="Changed stem v2?"), q("q2", "single_choice", "B", 2.0)]}]}))
    assert edit["current_version"] == 2 and edit["published_version"] == 1 and edit["status"] == "draft"
    # edit conflict on stale base
    stale = client.patch(f"/api/v1/p13/papers/{p['id']}", headers=editor["headers"], json={"base_version": 1, "title": "stale"})
    assert stale.status_code == 409
    # student still opens v1 before review/publish
    s_paper = data(client.get(f"/api/v1/p13/papers/{p['id']}", headers=student["headers"]))
    assert s_paper["published_version"] == 1 and s_paper["content"]["sections"][0]["questions"][0]["stem"] == "Question q1?"
    a2 = start(client, student, p["id"])
    assert a2["paper_version"] == 1
    data(client.post(f"/api/v1/p13/papers/{p['id']}/submit", headers=editor["headers"]))
    # reviewer approval needed before publish (v2 not yet approved)
    bad_publish = client.post(f"/api/v1/p13/papers/{p['id']}/publish", headers=reviewer["headers"])
    assert bad_publish.status_code == 409
    data(client.post(f"/api/v1/p13/papers/{p['id']}/review", headers=reviewer["headers"], json={"decision": "approve"}))
    pub = data(client.post(f"/api/v1/p13/papers/{p['id']}/publish", headers=reviewer["headers"]))
    assert pub["published_version"] == 2
    a3 = start(client, student, p["id"])
    assert a3["paper_version"] == 2 and a3["questions"][0]["stem"] == "Changed stem v2?"
    r3 = submit(client, student, a3["attempt_id"], answers={"q1": "A", "q2": "B"})
    assert r3["result"]["score"] == 2.0
    # old attempt keeps v1 snapshot and v1 score 4.0
    old = data(client.get(f"/api/v1/p13/attempts/{a1['attempt_id']}", headers=student["headers"]))
    assert old["paper_version"] == 1 and old["questions"][0]["stem"] == "Question q1?" and old["result"]["score"] == 4.0
    # student can still read old published version explicitly? new study must use new published
    assert client.post("/api/v1/p13/attempts", headers=student["headers"],
                       json={"paper_id": p["id"], "device_id": "dev-a", "version": 1}).status_code == 409
    # versions & diff
    vers = data(client.get(f"/api/v1/p13/papers/{p['id']}/versions", headers=editor["headers"]))
    assert [v["version"] for v in vers] == [1, 2] and vers[1]["is_published"]
    diff = data(client.get(f"/api/v1/p13/papers/{p['id']}/diff?from=1&to=2", headers=editor["headers"]))
    assert "q1" in diff["changed_questions"]


# ---------------------------------------------------------------------- P13-04
def test_p13_04_recovery_takeover_conflict_offline_sync_timeout(client, actors):
    import time
    from app.core.config import settings
    student, other = actors["student"], actors["other"]
    p = private_paper(client, student, duration_min=20)
    a = start(client, student, p["id"], device="android-sim", timed=True, duration_sec=300)
    aid = a["attempt_id"]
    s1 = data(client.patch(f"/api/v1/p13/attempts/{aid}", headers=student["headers"],
                           json={"device_id": "android-sim", "base_revision": 1, "answers": {"q1": "A"}, "current_idx": 1}))
    assert s1["revision"] == 2
    # stale base_revision conflict
    c = client.patch(f"/api/v1/p13/attempts/{aid}", headers=student["headers"],
                     json={"device_id": "android-sim", "base_revision": 1, "answers": {"q2": "B"}})
    assert c.status_code == 409 and "冲突" in c.json()["message"]

    # Web sees in-progress attempt, cannot write without takeover
    listed = data(client.get("/api/v1/p13/attempts?status=in_progress", headers=student["headers"]))
    assert any(x["attempt_id"] == aid for x in listed)
    seen = data(client.get(f"/api/v1/p13/attempts/{aid}?device_id=web-browser", headers=student["headers"]))
    assert seen["device_is_owner"] is False and seen["takeover_required"] is True
    denied = client.patch(f"/api/v1/p13/attempts/{aid}", headers=student["headers"],
                          json={"device_id": "web-browser", "answers": {"q2": "B"}})
    assert denied.status_code == 409 and denied.json()["code"] == 40961
    taken = data(client.post(f"/api/v1/p13/attempts/{aid}/takeover", headers=student["headers"],
                             json={"device_id": "web-browser"}))
    assert taken["device_is_owner"] is True and taken["owner_epoch"] == 2 and "旧设备" in taken["takeover"]["rule"]
    # old device cannot overwrite
    old_try = client.patch(f"/api/v1/p13/attempts/{aid}", headers=student["headers"],
                           json={"device_id": "android-sim", "answers": {"q1": "B"}})
    assert old_try.status_code == 409 and old_try.json()["code"] == 40961
    # Web continues answering and offline sync replays safely
    base = taken["revision"]
    sync_body = {"device_id": "web-browser", "events": [
        {"client_event_id": "evt-1", "attempt_id": aid, "base_revision": base, "answers": {"q2": "B"}, "elapsed_sec": 30},
        {"client_event_id": "evt-1", "attempt_id": aid, "base_revision": base, "answers": {"q2": "B"}, "elapsed_sec": 30},
        {"client_event_id": "evt-stale", "attempt_id": aid, "base_revision": 1, "answers": {"q1": "B"}},
        {"client_event_id": "evt-submit", "attempt_id": aid, "base_revision": base + 1,
         "submitted": True, "elapsed_sec": 55, "captured_at": "previous-day-offline"},
        {"client_event_id": "evt-after", "attempt_id": aid, "base_revision": base + 2, "answers": {"q1": "A"}},
    ]}
    sync = data(client.post("/api/v1/p13/sync/attempts", headers=student["headers"], json=sync_body))
    stat = [x["status"] for x in sync["results"]]
    assert stat[0] == "applied" and stat[1] == "duplicate" and stat[2] == "conflict"
    assert stat[3] == "submitted" and stat[4] == "already_submitted"
    assert sync["results"][3]["attempt"]["result"]["score"] == 4.0
    # repeated submit idempotent; wrongbook count unchanged
    again = submit(client, student, aid, device="web-browser")
    assert again["already_submitted"] is True and again["result"]["score"] == 4.0
    # another account cannot read or sync the attempt
    assert client.get(f"/api/v1/p13/attempts/{aid}", headers=other["headers"]).status_code == 404
    o_sync = data(client.post("/api/v1/p13/sync/attempts", headers=other["headers"], json={
        "device_id": "web-browser", "events": [{"client_event_id": "o1", "attempt_id": aid, "answers": {"q1": "A"}}]}))
    assert o_sync["results"][0]["status"] == "not_found"

    # countdown expiry: autosave rejected, submit accepted with timed_out
    t = start(client, student, p["id"], device="timer-dev", timed=True, duration_sec=1)
    time.sleep(1.1)
    exp = client.patch(f"/api/v1/p13/attempts/{t['attempt_id']}", headers=student["headers"],
                       json={"device_id": "timer-dev", "answers": {"q1": "A"}})
    assert exp.status_code == 409 and exp.json()["code"] == 40940
    done = submit(client, student, t["attempt_id"], device="timer-dev", answers={"q1": "A", "q2": "B"})
    assert done["result"]["timed_out"] is True and done["result"]["score"] == 4.0

    # random mode persists question and option order
    r = start(client, student, p["id"], device="rand-dev", mode="random")
    r2 = data(client.get(f"/api/v1/p13/attempts/{r['attempt_id']}?device_id=rand-dev", headers=student["headers"]))
    assert [x["id"] for x in r["questions"]] == [x["id"] for x in r2["questions"]]
    assert [o["key"] for o in r["questions"][0]["options"]] == [o["key"] for o in r2["questions"][0]["options"]]


# ---------------------------------------------------------------------- P13-06
def test_p13_06_reading_vocab_wrongbook_archive_reopen_cross_device(client, actors):
    editor, reviewer, student, other = actors["editor"], actors["reviewer"], actors["student"], actors["other"]
    p = public_paper(client, actors)
    assert client.get(f"/api/v1/p13/reading/{p['id']}", headers=other["headers"]).status_code == 200
    reading = data(client.get(f"/api/v1/p13/reading/{p['id']}", headers=student["headers"]))
    assert reading["answers_hidden"] is True
    q0 = reading["sections"][0]["questions"][0]
    assert "correct_answer" not in q0 and "explanation" not in q0 and "evidence" not in q0
    # vocab lookup/favorite/review
    look = data(client.get("/api/v1/p13/vocab/lookup?word=wind", headers=student["headers"]))
    assert look["found"] and look["external_call"] is False and "风" in look["translation"]
    fav = data(client.post("/api/v1/p13/vocab/favorite", headers=student["headers"], json={
        "word": "wind", "paper_id": p["id"], "paper_version": 1, "paragraph": 0, "sentence": PASSAGE1}))
    assert fav["review_added"] is False
    rev = data(client.post("/api/v1/p13/vocab/favorite/wind/review", headers=student["headers"]))
    assert rev["review_added"] is True and rev["fsrs_modified"] is False
    assert [x["word"] for x in data(client.get("/api/v1/p13/vocab/favorites", headers=student["headers"]))] == ["wind"]
    assert data(client.get("/api/v1/p13/vocab/favorites", headers=other["headers"])) == []

    # annotations pinned to version; v2 does not silently map old annotations/answers
    data(client.post(f"/api/v1/p13/reading/{p['id']}/annotations", headers=student["headers"],
                     json={"paper_version": 1, "paragraph": 0, "quote": "Wind power is a renewable source of energy.",
                           "note": "old annotation"}))
    # edit passage in v2 (first paragraph changes), submit/approve/publish
    new_paras = ["Solar power is a renewable source of energy.", PASSAGE2]
    data(client.patch(f"/api/v1/p13/papers/{p['id']}", headers=editor["headers"], json={
        "base_version": 1, "sections": [{"type": "READING", "title": "Reading Part",
                                          "passage": {"title": "Energy", "paragraphs": new_paras},
                                          "questions": [q("q1", "single_choice", "A", 2.0), q("q2", "single_choice", "B", 2.0)]}]}))
    data(client.post(f"/api/v1/p13/papers/{p['id']}/submit", headers=editor["headers"]))
    data(client.post(f"/api/v1/p13/papers/{p['id']}/review", headers=reviewer["headers"], json={"decision": "approve"}))
    data(client.post(f"/api/v1/p13/papers/{p['id']}/publish", headers=reviewer["headers"]))
    cur = data(client.get(f"/api/v1/p13/reading/{p['id']}/annotations", headers=student["headers"]))
    assert cur["version"] == 2 and cur["annotations"] == [] and cur["old_versions"] == [1] and cur["migration_note"]
    oldv = data(client.get(f"/api/v1/p13/reading/{p['id']}/annotations?version=1", headers=student["headers"]))
    assert len(oldv["annotations"]) == 1 and oldv["annotations"][0]["note"] == "old annotation"
    stale_quote = client.post(f"/api/v1/p13/reading/{p['id']}/annotations", headers=student["headers"],
                              json={"paper_version": 2, "paragraph": 0, "quote": "Wind power is a renewable source of energy."})
    assert stale_quote.status_code == 422

    # wrongbook: wrong q1 and q2 in v2 attempt
    a = start(client, student, p["id"], device="android-sim")
    r = submit(client, student, a["attempt_id"], device="android-sim", answers={"q1": "B", "q2": "A"})
    assert r["result"]["score"] == 0.0
    wb = data(client.get("/api/v1/p13/wrongbook", headers=student["headers"]))
    assert len(wb) == 2
    item = next(x for x in wb if x["question_id"] == "q1")
    assert item["first_answer"] == "B" and item["latest_answer"] == "B" and item["correct_answer"] == "A"
    assert item["wrong_count"] == 1 and item["paper_version"] == 2 and item["link"]["paper_id"] == p["id"]
    assert item["link"]["question_id"] == "q1"
    patched = data(client.patch(f"/api/v1/p13/wrongbook/{item['key']}", headers=student["headers"],
                                json={"add_tag": "细节定位错误", "archived": True}))
    assert patched["archived"] is True and "细节定位错误" in patched["error_tags"]
    # other user cannot access or patch this wrongbook, sees empty list
    assert client.patch(f"/api/v1/p13/wrongbook/{item['key']}", headers=other["headers"], json={"archived": False}).status_code == 404
    assert data(client.get("/api/v1/p13/wrongbook", headers=other["headers"])) == []
    # wrong practice attempt with wrong answer reopens archived item and increments wrong_count
    wp = start(client, student, p["id"], device="web", mode="wrong", question_ids=["q1"])
    assert len(wp["questions"]) == 1 and wp["questions"][0]["id"] == "q1"
    submit(client, student, wp["attempt_id"], device="web", answers={"q1": "C"})
    wb2 = data(client.get("/api/v1/p13/wrongbook", headers=student["headers"]))
    item2 = next(x for x in wb2 if x["question_id"] == "q1")
    assert item2["archived"] is False and item2["wrong_count"] == 2 and item2["latest_answer"] == "C"
    assert item2["first_answer"] == "B"
    assert data(client.get("/api/v1/p13/wrongbook", headers=student["headers"])) == wb2
    # correct once -> streak 1; correct twice -> auto archived; then wrong again reopens
    for expected_streak, expected_archived in ((1, False), (2, True)):
        wp = start(client, student, p["id"], device="web", mode="wrong", question_ids=["q1"])
        submit(client, student, wp["attempt_id"], device="web", answers={"q1": "A"})
        cur_item = next(x for x in data(client.get("/api/v1/p13/wrongbook", headers=student["headers"])) if x["question_id"] == "q1")
        assert cur_item["correct_streak"] == expected_streak and cur_item["archived"] is expected_archived
        assert cur_item["wrong_count"] == 2  # correct practice does not inflate wrong count
    wp = start(client, student, p["id"], device="web", mode="wrong", question_ids=["q1"])
    submit(client, student, wp["attempt_id"], device="web", answers={"q1": "B"})
    final = next(x for x in data(client.get("/api/v1/p13/wrongbook", headers=student["headers"])) if x["question_id"] == "q1")
    assert final["archived"] is False and final["wrong_count"] == 3 and final["correct_streak"] == 0
    # wrongbook reflects other device's wrong attempt
    other_device_wb = data(client.get("/api/v1/p13/wrongbook", headers=student["headers"]))
    assert next(x for x in other_device_wb if x["question_id"] == "q1")["last_attempt_id"] == wp["attempt_id"]


# ---------------------------------------------------------------------- P13-07
def test_p13_07_writing_cross_device_versions_feedback_and_ai_failure(client, actors):
    from app.core.config import settings
    student, other = actors["student"], actors["other"]
    prompts = data(client.get("/api/v1/p13/writing/prompts", headers=student["headers"]))
    assert len(prompts) >= 2 and prompts[0]["source_type"] == "ORIGINAL_MOCK"
    pid = prompts[0]["id"]
    d0 = data(client.get(f"/api/v1/p13/writing/drafts/{pid}", headers=student["headers"]))
    assert d0["content"] == "" and d0["revision"] == 0
    draft = "i think our campus should start a green program. We can plant trees and recycle paper.\nEveryone should join us. "
    d1 = data(client.put(f"/api/v1/p13/writing/drafts/{pid}", headers=student["headers"],
                         json={"content": draft, "base_revision": 0, "device_id": "android-sim"}))
    assert d1["revision"] == 1
    d2 = data(client.put(f"/api/v1/p13/writing/drafts/{pid}", headers=student["headers"],
                         json={"content": draft + "We need more bins.", "base_revision": 1, "device_id": "web-chrome"}))
    assert d2["revision"] == 2 and len(d2["versions"]) == 2
    stale = client.put(f"/api/v1/p13/writing/drafts/{pid}", headers=student["headers"],
                       json={"content": "stale overwrite", "base_revision": 1, "device_id": "other"})
    assert stale.status_code == 409
    latest = data(client.get(f"/api/v1/p13/writing/drafts/{pid}", headers=student["headers"]))
    assert latest["revision"] == 2 and "more bins" in latest["content"]
    d3 = data(client.put(f"/api/v1/p13/writing/drafts/{pid}", headers=student["headers"],
                         json={"content": latest["content"] + " Thanks for reading.", "base_revision": 2, "device_id": "web-chrome"}))
    assert d3["revision"] == 3
    # other user draft remains isolated
    assert data(client.get(f"/api/v1/p13/writing/drafts/{pid}", headers=other["headers"]))["revision"] == 0

    sub1 = data(client.post("/api/v1/p13/writing/submissions", headers=student["headers"],
                            json={"prompt_id": pid, "content": draft, "device_id": "android-sim"}))
    sid1 = sub1["submission_id"]
    assert sub1["original_content"] == draft and len(sub1["feedbacks"]) == 1
    fb = sub1["feedbacks"][0]
    assert fb["source"] == "mock" and "非官方" in fb["label"] and fb["original_preserved"] is True
    assert set(fb["dimensions"]) == {"content", "structure", "vocabulary", "grammar", "task_completion"}
    assert fb["suggestions"]
    for sug in fb["suggestions"]:
        if sug["quote"]:
            assert draft[sug["start"]:sug["end"]] == sug["quote"]
    s0 = fb["suggestions"][0]
    accepted = data(client.patch(
        f"/api/v1/p13/writing/submissions/{sid1}/feedbacks/{fb['feedback_id']}/suggestions/{s0['suggestion_id']}",
        headers=student["headers"], json={"action": "accept"}))
    assert next(x for x in accepted["suggestions"] if x["suggestion_id"] == s0["suggestion_id"])["state"] == "accepted"
    assert accepted["content_preserved"] is True
    undone = data(client.patch(
        f"/api/v1/p13/writing/submissions/{sid1}/feedbacks/{fb['feedback_id']}/suggestions/{s0['suggestion_id']}",
        headers=student["headers"], json={"action": "undo"}))
    assert next(x for x in undone["suggestions"] if x["suggestion_id"] == s0["suggestion_id"])["state"] == "undone"
    # regenerate keeps old feedback and original
    regen = data(client.post(f"/api/v1/p13/writing/submissions/{sid1}/feedback", headers=student["headers"]))
    assert len(regen["submission"]["feedbacks"]) == 2 and regen["generated_feedback"]["feedback_id"] != fb["feedback_id"]
    assert regen["submission"]["content"] == draft
    # second version + compare; first original immutable
    draft2 = draft.replace("i think", "I believe") + " In conclusion, the program will help everyone."
    sub2 = data(client.post("/api/v1/p13/writing/submissions", headers=student["headers"], json={
        "prompt_id": pid, "content": draft2, "parent_submission_id": sid1, "device_id": "web-chrome"}))
    cmp = data(client.get(f"/api/v1/p13/writing/compare?from={sid1}&to={sub2['submission_id']}", headers=student["headers"]))
    assert cmp["from_word_count"] == sub1["word_count"] and cmp["to_word_count"] > cmp["from_word_count"]
    assert cmp["originals"]["from"] == draft and cmp["originals"]["to"] == draft2
    first_again = data(client.get(f"/api/v1/p13/writing/submissions/{sid1}", headers=student["headers"]))
    assert first_again["content"] == draft and first_again["originals_immutable"] is True

    # unauthorized AI real mode: no paid call, original submission persists, old data intact
    monkeypatch = pytest.MonkeyPatch()
    try:
        monkeypatch.setattr(settings, "p13_ai_mode", "real")
        failed = data(client.post("/api/v1/p13/writing/submissions", headers=student["headers"],
                                  json={"prompt_id": pid, "content": "Model outage must not delete this original."}))
        assert failed["content"] == "Model outage must not delete this original."
        assert failed["feedback_status"] == "failed" and failed["feedbacks"] == [] and "未授权" in failed["feedback_error"]
        r = client.post(f"/api/v1/p13/writing/submissions/{sid1}/feedback", headers=student["headers"])
        assert r.status_code == 503 and "未授权" in r.json()["message"]
    finally:
        monkeypatch.undo()
    still = data(client.get(f"/api/v1/p13/writing/submissions/{sid1}", headers=student["headers"]))
    assert still["content"] == draft and len(still["feedbacks"]) == 2
    # AI candidate validation: never touches public answers, low-confidence pending review
    before_hash = data(client.get("/api/v1/p13/writing/prompts", headers=student["headers"]))[0]["id"]
    cand = data(client.post("/api/v1/p13/ai/generate-question", headers=student["headers"],
                            json={"target_word": "wind", "passage": PASSAGE1 + " " + PASSAGE2}))
    assert cand["published"] is False and cand["paid_call"] is False and cand["public_answer_modified"] is False
    assert cand["validation"]["valid"] is True and cand["review_status"] == "candidate"
    bad_cand = data(client.post("/api/v1/p13/ai/generate-question", headers=student["headers"],
                                json={"target_word": "nonexistentword", "passage": PASSAGE1}))
    assert bad_cand["validation"]["valid"] is False and bad_cand["review_status"] == "pending_review"
    assert "target_word" in " ".join(bad_cand["validation"]["issues"])
    # other user access denied to submission/regenerate
    assert client.get(f"/api/v1/p13/writing/submissions/{sid1}", headers=other["headers"]).status_code == 404
    assert client.post(f"/api/v1/p13/writing/submissions/{sid1}/feedback", headers=other["headers"]).status_code == 404
    assert before_hash == prompts[0]["id"]


# ---------------------------------------------------------------------- P13-08
def test_p13_08_speaking_text_only_permission_recording_delete(client, actors):
    from app.services.p13 import store
    student, other = actors["student"], actors["other"]
    scenarios = data(client.get("/api/v1/p13/speaking/scenarios", headers=student["headers"]))
    assert {s["id"] for s in scenarios} >= {"sp-library", "sp-reading"}
    # permission denied -> still create text-mode session and finish
    sess = data(client.post("/api/v1/p13/speaking/sessions", headers=student["headers"],
                            json={"scenario_id": "sp-reading", "mode": "text", "permission_denied": True}))
    assert sess["permission_denied"] is True and sess["note"].startswith("仅基于文本")
    # empty / failed recognition text rejected clearly, session still usable
    bad = client.post(f"/api/v1/p13/speaking/sessions/{sess['session_id']}/turns", headers=student["headers"],
                      json={"text": "   ", "transcript_source": "recognition_failed"})
    assert bad.status_code == 422
    turn = data(client.post(f"/api/v1/p13/speaking/sessions/{sess['session_id']}/turns", headers=student["headers"],
                            json={"text": "Wind power is a renewable source of energy.", "transcript_source": "text_fallback"}))
    ev = turn["latest_evaluation"]
    assert ev["feedback_type"] == "text_only" and ev["acoustic_evaluated"] is False
    assert ev["pronunciation_score"] is None and ev["phoneme_score"] is None and ev["acoustic_model"] is None
    assert "未接入真实声学评估服务" in ev["disclaimer"]

    # pre-recorded / local recording metadata only; no server audio bytes, delete works
    rec = data(client.post("/api/v1/p13/speaking/recordings", headers=student["headers"],
                           json={"recording_id": "rec-qa-1", "mime": "audio/webm", "size": 2048, "duration_ms": 1500}))
    assert rec["local_only"] is True and rec["server_audio_bytes"] == 0
    got = data(client.get("/api/v1/p13/speaking/recordings/rec-qa-1", headers=student["headers"]))
    assert got["recording_id"] == "rec-qa-1"
    turn2 = data(client.post(f"/api/v1/p13/speaking/sessions/{sess['session_id']}/turns", headers=student["headers"],
                             json={"text": "This is my second attempt at the sentence.", "recording_ref": "rec-qa-1"}))
    assert len(turn2["turns"]) == 2
    deleted = data(client.delete("/api/v1/p13/speaking/recordings/rec-qa-1", headers=student["headers"]))
    assert deleted["deleted"] is True and deleted["server_audio_bytes"] == 0
    assert client.get("/api/v1/p13/speaking/recordings/rec-qa-1", headers=student["headers"]).status_code == 404
    assert client.post(f"/api/v1/p13/speaking/sessions/{sess['session_id']}/turns", headers=student["headers"],
                       json={"text": "using deleted recording", "recording_ref": "rec-qa-1"}).status_code == 404
    # no audio files were written to server data dir
    assert not any(p.suffix in (".webm", ".wav", ".mp3", ".m4a") for p in store.data_root().rglob("*"))
    # dialogue history persists with mock assistant reply
    dlg = data(client.post("/api/v1/p13/speaking/sessions", headers=student["headers"],
                           json={"scenario_id": "sp-library", "mode": "dialogue"}))
    assert dlg["turns"][0]["role"] == "assistant"
    after = data(client.post(f"/api/v1/p13/speaking/sessions/{dlg['session_id']}/turns", headers=student["headers"],
                             json={"text": "I would like to borrow a book about energy."}))
    assert after["turns"][-2]["role"] == "user" and after["turns"][-1]["role"] == "assistant"
    assert "borrow" in after["turns"][-1]["text"].lower() or "reserve" in after["turns"][-1]["text"].lower()
    history = data(client.get("/api/v1/p13/speaking/sessions", headers=student["headers"]))
    assert len(history) == 2
    # other account gets 404 on session, recording, and cannot attach it
    assert client.get(f"/api/v1/p13/speaking/sessions/{sess['session_id']}", headers=other["headers"]).status_code == 404
    rec2 = data(client.post("/api/v1/p13/speaking/recordings", headers=student["headers"],
                            json={"recording_id": "rec-qa-2", "mime": "audio/webm", "size": 100}))
    assert client.get("/api/v1/p13/speaking/recordings/rec-qa-2", headers=other["headers"]).status_code == 404
    assert client.delete("/api/v1/p13/speaking/recordings/rec-qa-2", headers=other["headers"]).status_code == 404
    assert client.post(f"/api/v1/p13/speaking/sessions/{sess['session_id']}/turns", headers=other["headers"],
                       json={"text": "steal", "recording_ref": "rec-qa-2"}).status_code == 404


# ---------------------------------------------------------------------- P13-09 sources / permissions
def test_p13_09_access_control_and_publication_license_gates(client, actors):
    editor, reviewer, student, other = actors["editor"], actors["reviewer"], actors["student"], actors["other"]
    # student cannot create public paper or access admin endpoints
    raw = build_test_paper_json()
    assert client.post("/api/v1/p13/papers", headers=student["headers"],
                       json={"visibility": "public", "content": raw}).status_code == 403
    assert client.get("/api/v1/p13/admin/papers", headers=student["headers"]).status_code == 403
    assert client.get("/api/v1/p13/admin/summary", headers=student["headers"]).status_code == 403
    assert client.get("/api/v1/p13/ai/candidates", headers=student["headers"]).status_code == 403
    # private paper isolation
    priv = private_paper(client, student, title="Private Draft Only")
    assert all(p["id"] != priv["id"] for p in data(client.get("/api/v1/p13/papers", headers=other["headers"])))
    for path in (f"/api/v1/p13/papers/{priv['id']}", f"/api/v1/p13/papers/{priv['id']}/versions",
                 f"/api/v1/p13/reading/{priv['id']}", f"/api/v1/p13/reading/{priv['id']}/annotations"):
        assert client.get(path, headers=other["headers"]).status_code == 404, path
    assert client.post("/api/v1/p13/attempts", headers=other["headers"],
                       json={"paper_id": priv["id"], "device_id": "x"}).status_code == 404
    assert client.patch(f"/api/v1/p13/papers/{priv['id']}", headers=other["headers"],
                        json={"title": "hijack"}).status_code == 404
    # draft private paper is not visible to other; public draft hidden from students until publish
    public = public_paper(client, actors, title="Public Gate Paper", publish=False)
    assert public["status"] == "approved" and public["published_version"] is None
    student_papers = data(client.get("/api/v1/p13/papers", headers=student["headers"]))
    assert all(p["id"] != public["id"] for p in student_papers)
    assert client.get(f"/api/v1/p13/papers/{public['id']}", headers=student["headers"]).status_code == 404
    data(client.post(f"/api/v1/p13/papers/{public['id']}/publish", headers=reviewer["headers"]))

    # source/license publication gates: official past paper without verified license/authorization denied
    def mk_public(**kw):
        payload = {"title": kw.get("title", "Gate " + uuid.uuid4().hex[:6]), "system_id": "KAOYAN_1",
                   "source_type": kw.get("source_type", "OFFICIAL_PAST_PAPER"),
                   "license_status": kw.get("license_status", "UNVERIFIED"),
                   "authorization_note": kw.get("authorization_note", ""),
                   "sections": [{"type": "READING", "title": "R", "questions": [q("q1", "single_choice", "A", 2.0)]}]}
        p = data(client.post("/api/v1/p13/papers", headers=editor["headers"], json={"visibility": "public", "content": payload}))
        data(client.post(f"/api/v1/p13/papers/{p['id']}/submit", headers=editor["headers"]))
        return p

    p_bad1 = mk_public(title="Unauthorized Official Paper")
    r_app = client.post(f"/api/v1/p13/papers/{p_bad1['id']}/review", headers=reviewer["headers"], json={"decision": "approve"})
    assert r_app.status_code == 422 and "授权" in r_app.json()["message"]
    r_rej = data(client.post(f"/api/v1/p13/papers/{p_bad1['id']}/review", headers=reviewer["headers"], json={"decision": "reject"}))
    assert r_rej["status"] == "rejected"
    p_bad2 = mk_public(title="Official Verified No Note", license_status="VERIFIED")
    # editor cannot review
    assert client.post(f"/api/v1/p13/papers/{p_bad2['id']}/review", headers=editor["headers"], json={"decision": "approve"}).status_code == 403
    r2 = client.post(f"/api/v1/p13/papers/{p_bad2['id']}/review", headers=reviewer["headers"], json={"decision": "approve"})
    assert r2.status_code == 422
    p_bad3 = mk_public(title="Original Unverified", source_type="ORIGINAL_MOCK", license_status="UNVERIFIED")
    assert client.post(f"/api/v1/p13/papers/{p_bad3['id']}/review", headers=reviewer["headers"], json={"decision": "approve"}).status_code == 422
    p_bad4 = mk_public(title="AI Paper Public", source_type="AI_GENERATED", license_status="SELF_AUTHORED")
    assert client.post(f"/api/v1/p13/papers/{p_bad4['id']}/review", headers=reviewer["headers"], json={"decision": "approve"}).status_code == 422
    # valid official with verified authorization note passes
    p_ok = mk_public(title="Authorized Official Sample", license_status="VERIFIED", authorization_note="pytest fixture written authorization")
    data(client.post(f"/api/v1/p13/papers/{p_ok['id']}/review", headers=reviewer["headers"], json={"decision": "approve"}))
    pub_ok = data(client.post(f"/api/v1/p13/papers/{p_ok['id']}/publish", headers=reviewer["headers"]))
    assert pub_ok["published_version"] == 1 and pub_ok["source_type"] == "OFFICIAL_PAST_PAPER"
    # reviewer cannot approve own submission (submit as editor, reviewer tries; admin? use reviewer fabricating own public via editor)
    # catalog inventory reflects systems and policies, no fake official provenance
    cat = data(client.get("/api/v1/p13/catalog", headers=student["headers"]))
    assert {s["id"] for s in cat["inventory"]["systems"]} >= {"CET4", "CET6", "KAOYAN_1", "KAOYAN_2", "GENERAL"}
    assert cat["inventory"]["source_policy"] and cat["inventory"]["official_verified_papers"] == 1
    assert cat["acoustic_evaluation"]["available"] is False
    assert cat["android_native_p13"]["implemented"] is False
    assert all(p["source_type"] == "ORIGINAL_MOCK" or p["license_status"] == "VERIFIED"
               for p in cat["papers"] if p["visibility"] == "public" and p["published_version"])
    assert cat["scoring_version"] == "p13-score-v1"
    # private writing draft isolation: other's draft is separate empty
    d = data(client.put("/api/v1/p13/writing/drafts/wp-cet4-campus", headers=student["headers"],
                        json={"content": "private draft secret", "base_revision": 0}))
    assert d["content"] == "private draft secret"
    other_d = data(client.get("/api/v1/p13/writing/drafts/wp-cet4-campus", headers=other["headers"]))
    assert other_d["content"] == "" and other_d["revision"] == 0
    # admin summary staff-only and reports counts
    summary = data(client.get("/api/v1/p13/admin/summary", headers=editor["headers"]))
    assert summary["papers"] >= 1 and summary["systems"] == ["CET4", "CET6", "KAOYAN_1", "KAOYAN_2", "GENERAL"]