from fastapi.testclient import TestClient

from app.main import app
from app.services.vocab import seed
from tests.auth_helpers import register


def test_packs_and_new_queue_follow_seed_order():
    with TestClient(app) as client:
        c = register(client)
        packs = c.get("/api/v1/vocab/packs")
        assert packs.status_code == 200, packs.text
        items = packs.json()["data"]["items"]
        assert len(items) == 6
        by_id = {p["id"]: p for p in items}
        assert by_id["CET4"]["word_count"] == 5
        assert by_id["DAILY"]["word_count"] == 2
        assert all(p["learned"] == 0 and p["due"] == 0 for p in items)

        q = c.get("/api/v1/vocab/queue?pack_id=CET4&mode=new&limit=3")
        assert q.status_code == 200, q.text
        data = q.json()["data"]
        assert data["new_count"] == 5
        assert [w["id"] for w in data["items"]] == [1, 2, 3]
        first = data["items"][0]
        assert first["word"] == "address"
        assert first["phonetic"] == "/əˈdres/"
        assert first["meanings"][0]["meaning"] == "地址；演讲；致辞"
        assert first["example"]["en"].startswith("We must address")
        assert first["state"] == "new" and first["progress"] is None

        words = c.get("/api/v1/vocab/packs/CET4/words?limit=2&offset=1")
        assert words.status_code == 200
        body = words.json()["data"]
        assert body["total"] == 5
        assert [w["word"] for w in body["items"]] == ["compromise", "exploit"]

        missing = c.get("/api/v1/vocab/queue?pack_id=NOPE")
        assert missing.status_code == 404
        assert missing.json()["code"] == 40401


def test_review_updates_progress_review_log_and_dashboard():
    with TestClient(app) as client:
        c = register(client)
        bad = c.post("/api/v1/vocab/review", json={"word_id": 1, "pack_id": "CET4", "rating": 9})
        assert bad.status_code == 400
        wrong_pack = c.post("/api/v1/vocab/review", json={"word_id": 9, "pack_id": "CET4", "rating": 3})
        assert wrong_pack.status_code == 400

        r1 = c.post("/api/v1/vocab/review",
                    json={"word_id": 1, "pack_id": "CET4", "rating": 3, "duration_ms": 1800})
        assert r1.status_code == 200, r1.text
        data = r1.json()["data"]
        progress = data["progress"]
        assert progress["word_text"] == "address"
        assert progress["reps"] == 1 and progress["lapses"] == 0
        assert progress["stability"] == 1.2  # fsrs variant initial_stability[3]
        assert progress["mastery_level"] == 1
        assert data["review"]["rating_name"] == "good"
        assert data["review"]["phase"] == "new"
        assert data["review"]["interval_days"] > 0
        first_id, first_due = progress["id"], progress["due_at"]

        # Same (user, word, pack) updates the existing progress row instead of duplicating it.
        r2 = c.post("/api/v1/vocab/review",
                    json={"word_id": 1, "pack_id": "CET4", "rating": 1, "duration_ms": 2600})
        assert r2.status_code == 200, r2.text
        p2 = r2.json()["data"]["progress"]
        assert p2["id"] == first_id
        assert p2["reps"] == 2 and p2["lapses"] == 1
        assert p2["mastery_level"] == 0
        assert p2["stability"] < progress["stability"]
        assert r2.json()["data"]["review"]["phase"] == "forgotten"
        assert first_due != p2["due_at"]

        # Queue no longer offers the reviewed word as new.
        q = c.get("/api/v1/vocab/queue?pack_id=CET4&mode=new&limit=10").json()["data"]
        assert q["new_count"] == 4
        assert 1 not in [w["id"] for w in q["items"]]

        packs = {p["id"]: p for p in c.get("/api/v1/vocab/packs").json()["data"]["items"]}
        assert packs["CET4"]["learned"] == 1

        dash = c.get("/api/v1/statistics/dashboard").json()["data"]
        assert dash["vocab"]["tracked"] == 1
        assert dash["vocab"]["total_reviews"] == 2

        # Another user has an untouched, isolated account.
        other = register(client)
        q_other = other.get("/api/v1/vocab/queue?pack_id=CET4&mode=new&limit=10").json()["data"]
        assert q_other["new_count"] == 5
        assert other.get("/api/v1/statistics/dashboard").json()["data"]["vocab"]["tracked"] == 0


def test_sentences_crud_validation_and_isolation():
    with TestClient(app) as client:
        c = register(client)
        payload = {
            "id": "sentence-e2e-1", "word_id": 1, "pack_id": "KAOYAN_1", "word_text": "address",
            "sentence_en": "We must address the issue.", "sentence_zh": "我们必须处理这个问题。",
        }
        put = c.put("/api/v1/sentences", json=payload)
        assert put.status_code == 200, put.text
        item = put.json()["data"]["item"]
        assert item["id"] == "sentence-e2e-1"
        assert item["sentence_zh"] == "我们必须处理这个问题。"
        assert item["deleted_at"] == 0

        listed = c.get("/api/v1/sentences").json()["data"]
        assert listed["total"] == 1 and listed["items"][0]["sentence_en"] == "We must address the issue."

        empty = c.put("/api/v1/sentences", json={"word_id": 1, "pack_id": "CET4", "word_text": "address",
                                                  "sentence_en": "  "})
        assert empty.status_code == 400

        other = register(client)
        assert other.get("/api/v1/sentences").json()["data"]["total"] == 0
        hijack = other.put("/api/v1/sentences", json={**payload, "sentence_en": "hijacked"})
        assert hijack.status_code == 409
        forbidden = other.delete("/api/v1/sentences/sentence-e2e-1")
        assert forbidden.status_code == 403

        deleted = c.delete("/api/v1/sentences/sentence-e2e-1")
        assert deleted.status_code == 200 and deleted.json()["data"]["deleted"] is True
        assert c.get("/api/v1/sentences").json()["data"]["total"] == 0
        tomb = c.get("/api/v1/sentences?include_deleted=true").json()["data"]["items"]
        assert len(tomb) == 1 and tomb[0]["deleted_at"] > 0
        assert c.delete("/api/v1/sentences/not-exist").status_code == 404


def test_notes_upsert_per_word_and_isolation():
    with TestClient(app) as client:
        c = register(client)
        first = c.put("/api/v1/notes", json={
            "id": "note-e2e-1", "word_id": 2, "pack_id": "KAOYAN_1", "word_text": "compromise",
            "content": "初次记录"})
        assert first.status_code == 200, first.text
        note = first.json()["data"]["item"]
        assert note["id"] == "note-e2e-1" and note["content"] == "初次记录"

        # Same word+pack without id overwrites the same row (one note per word).
        second = c.put("/api/v1/notes", json={
            "word_id": 2, "pack_id": "KAOYAN_1", "word_text": "compromise", "content": "易混：危及；损害"})
        assert second.status_code == 200, second.text
        note2 = second.json()["data"]["item"]
        assert note2["id"] == "note-e2e-1"
        assert note2["content"] == "易混：危及；损害"
        listed = c.get("/api/v1/notes").json()["data"]
        assert listed["total"] == 1

        empty = c.put("/api/v1/notes", json={"word_id": 2, "pack_id": "KAOYAN_1", "word_text": "compromise",
                                               "content": ""})
        assert empty.status_code == 400

        other = register(client)
        assert other.get("/api/v1/notes").json()["data"]["total"] == 0
        # Another user writing the same word+pack gets their own row, untouched by the first user.
        other_note = other.put("/api/v1/notes", json={
            "word_id": 2, "pack_id": "KAOYAN_1", "word_text": "compromise", "content": "别人的笔记"})
        assert other_note.status_code == 200
        assert other_note.json()["data"]["item"]["id"] != "note-e2e-1"
        assert other.delete("/api/v1/notes/note-e2e-1").status_code == 403
        clash = other.put("/api/v1/notes", json={
            "id": "note-e2e-1", "word_id": 3, "pack_id": "CET4", "word_text": "exploit", "content": "抢注"})
        assert clash.status_code == 409

        assert c.delete("/api/v1/notes/note-e2e-1").status_code == 200
        assert c.get("/api/v1/notes").json()["data"]["total"] == 0
        tomb = c.get("/api/v1/notes?include_deleted=true").json()["data"]["items"]
        assert len(tomb) == 1 and tomb[0]["deleted_at"] > 0
        assert c.delete("/api/v1/notes/missing").status_code == 404


def test_seed_matches_android_pack_ids():
    assert set(seed.PACK_WORDS) == {p["id"] for p in seed.PACKS}
    for ids in seed.PACK_WORDS.values():
        assert all(i in seed.WORD_BY_ID for i in ids)
    assert seed.PACK_WORDS["KAOYAN_1"] == [1, 2, 4, 7, 8]


def test_sync_pull_includes_sentences_and_notes_with_tombstones():
    with TestClient(app) as client:
        c = register(client)
        baseline = c.get("/api/v1/sync/pull", params={"cursor": 0}).json()["data"]
        assert baseline["changes"] == []
        cursor0 = baseline["cursor"]

        sid, nid = "sentence-pull-1", "note-pull-1"
        put_s = c.put("/api/v1/sentences", json={
            "id": sid, "word_id": 1, "pack_id": "CET4", "word_text": "address",
            "sentence_en": "We must address the issue.", "sentence_zh": "我们必须处理这个问题。",
        })
        assert put_s.status_code == 200, put_s.text
        put_n = c.put("/api/v1/notes", json={
            "id": nid, "word_id": 1, "pack_id": "CET4", "word_text": "address",
            "content": "address 作动词时是“处理；致辞”。",
        })
        assert put_n.status_code == 200, put_n.text

        first = c.get("/api/v1/sync/pull", params={"cursor": cursor0}).json()["data"]
        changes = first["changes"]
        assert len(changes) == 2
        assert [ch["seq"] for ch in changes] == sorted(ch["seq"] for ch in changes)
        sentence_changes = [ch for ch in changes if ch["entity_type"] == "saved_sentence"]
        note_changes = [ch for ch in changes if ch["entity_type"] == "word_note"]
        assert len(sentence_changes) == 1 and len(note_changes) == 1
        upstream_sentence = sentence_changes[0]
        assert upstream_sentence["entity_id"] == sid
        assert upstream_sentence["operation"] == "upsert"
        assert upstream_sentence["payload"]["sentence_en"] == "We must address the issue."
        assert upstream_sentence["payload"]["sentence_zh"] == "我们必须处理这个问题。"
        assert upstream_sentence["payload"]["word_text"] == "address"
        assert upstream_sentence["payload"]["deleted_at"] == 0
        upstream_note = note_changes[0]
        assert upstream_note["entity_id"] == nid
        assert upstream_note["operation"] == "upsert"
        assert upstream_note["payload"]["content"] == "address 作动词时是“处理；致辞”。"
        assert upstream_note["payload"]["deleted_at"] == 0
        cursor1 = first["cursor"]
        assert cursor1 >= max(upstream_sentence["seq"], upstream_note["seq"])

        assert c.delete(f"/api/v1/sentences/{sid}").status_code == 200
        assert c.delete(f"/api/v1/notes/{nid}").status_code == 200

        # Incremental pull from the previous cursor only yields the two tombstones.
        second = c.get("/api/v1/sync/pull", params={"cursor": cursor1}).json()["data"]
        delta = second["changes"]
        assert len(delta) == 2
        assert all(ch["seq"] > cursor1 for ch in delta)
        by_type = {ch["entity_type"]: ch for ch in delta}
        assert set(by_type) == {"saved_sentence", "word_note"}
        assert by_type["saved_sentence"]["entity_id"] == sid
        assert by_type["saved_sentence"]["operation"] == "delete"
        assert by_type["saved_sentence"]["payload"]["deleted_at"] > 0
        assert by_type["word_note"]["entity_id"] == nid
        assert by_type["word_note"]["operation"] == "delete"
        assert by_type["word_note"]["payload"]["deleted_at"] > 0
        assert second["cursor"] > cursor1

        # Append-only feed: nothing new after the latest cursor.
        third = c.get("/api/v1/sync/pull", params={"cursor": second["cursor"]}).json()["data"]
        assert third["changes"] == [] and third["cursor"] == second["cursor"]

        live = c.get("/api/v1/sentences").json()["data"]
        assert live["total"] == 0 and live["items"] == []
        tomb = c.get("/api/v1/sentences", params={"include_deleted": True}).json()["data"]
        assert tomb["total"] == 1
        assert tomb["items"][0]["id"] == sid and tomb["items"][0]["deleted_at"] > 0
        assert c.get("/api/v1/notes").json()["data"]["total"] == 0
        note_tomb = c.get("/api/v1/notes", params={"include_deleted": True}).json()["data"]
        assert note_tomb["total"] == 1
        assert note_tomb["items"][0]["id"] == nid and note_tomb["items"][0]["deleted_at"] > 0

        # Status reports the cursor plus the legacy entity counters (personal content rides the feed).
        status = c.get("/api/v1/sync/status").json()["data"]
        assert status["cursor"] == second["cursor"]
        assert set(status["counts"]) == {
            "progress", "review_logs", "exam_attempts", "wrong_questions", "checkins",
        }
        assert status["last_change_at"] > 0


def test_sentence_note_put_is_idempotent():
    with TestClient(app) as client:
        c = register(client)
        sid = "sentence-idem-1"
        payload = {
            "id": sid, "word_id": 1, "pack_id": "CET4", "word_text": "address",
            "sentence_en": "We must address the issue.", "sentence_zh": "我们必须处理这个问题。",
        }
        first = c.put("/api/v1/sentences", json=payload)
        assert first.status_code == 200, first.text
        first_item = first.json()["data"]["item"]
        second = c.put("/api/v1/sentences", json=payload)
        assert second.status_code == 200, second.text
        second_item = second.json()["data"]["item"]
        assert second_item["id"] == first_item["id"] == sid
        assert second_item["created_at"] == first_item["created_at"]
        assert second_item["sentence_en"] == first_item["sentence_en"]
        listed = c.get("/api/v1/sentences").json()["data"]
        assert listed["total"] == 1 and len(listed["items"]) == 1

        # Same id with new text overwrites in place: updated_at never moves backwards.
        edited = c.put("/api/v1/sentences", json={
            **payload,
            "sentence_en": "We must address the real issue.",
            "sentence_zh": "我们必须处理真正的问题。",
        })
        assert edited.status_code == 200, edited.text
        edited_item = edited.json()["data"]["item"]
        assert edited_item["id"] == sid
        assert edited_item["sentence_en"] == "We must address the real issue."
        assert edited_item["sentence_zh"] == "我们必须处理真正的问题。"
        assert edited_item["updated_at"] >= first_item["updated_at"]
        assert edited_item["created_at"] == first_item["created_at"]
        listed = c.get("/api/v1/sentences").json()["data"]
        assert listed["total"] == 1
        assert listed["items"][0]["sentence_en"] == "We must address the real issue."

        # Notes are unique per (user, word_id, pack_id): another id for the same word overwrites it.
        n1 = c.put("/api/v1/notes", json={
            "id": "note-idem-1", "word_id": 1, "pack_id": "CET4",
            "word_text": "address", "content": "第一版笔记",
        })
        assert n1.status_code == 200, n1.text
        n2 = c.put("/api/v1/notes", json={
            "id": "note-idem-2", "word_id": 1, "pack_id": "CET4",
            "word_text": "address", "content": "第二版笔记",
        })
        assert n2.status_code == 200, n2.text
        note = n2.json()["data"]["item"]
        assert note["id"] == "note-idem-1"
        assert note["content"] == "第二版笔记"
        assert note["updated_at"] >= n1.json()["data"]["item"]["updated_at"]
        notes = c.get("/api/v1/notes").json()["data"]
        assert notes["total"] == 1 and notes["items"][0]["content"] == "第二版笔记"

        # Blank input is rejected and never creates or mutates rows.
        assert c.put("/api/v1/sentences", json={**payload, "sentence_en": "   "}).status_code == 400
        assert c.put("/api/v1/sentences", json={**payload, "word_text": "\t "}).status_code == 400
        assert c.put("/api/v1/notes", json={
            "id": "note-idem-1", "word_id": 1, "pack_id": "CET4",
            "word_text": "address", "content": "  ",
        }).status_code == 400
        assert c.put("/api/v1/notes", json={
            "word_id": 1, "pack_id": "CET4", "word_text": "address", "content": "",
        }).status_code == 400
        assert c.get("/api/v1/sentences").json()["data"]["total"] == 1
        notes = c.get("/api/v1/notes").json()["data"]
        assert notes["total"] == 1 and notes["items"][0]["content"] == "第二版笔记"


def test_pull_and_personal_content_are_user_isolated():
    with TestClient(app) as client:
        owner = register(client)
        other = register(client)
        sid, nid = "sentence-iso-1", "note-iso-1"
        assert owner.put("/api/v1/sentences", json={
            "id": sid, "word_id": 1, "pack_id": "CET4", "word_text": "address",
            "sentence_en": "We must address the issue.",
        }).status_code == 200
        assert owner.put("/api/v1/notes", json={
            "id": nid, "word_id": 1, "pack_id": "CET4", "word_text": "address",
            "content": "账号 A 的笔记",
        }).status_code == 200
        assert owner.delete(f"/api/v1/sentences/{sid}").status_code == 200
        assert owner.delete(f"/api/v1/notes/{nid}").status_code == 200

        # Account B sees neither the changes nor the (tombstoned) personal content of account A.
        other_pull = other.get("/api/v1/sync/pull", params={"cursor": 0}).json()["data"]
        assert other_pull["changes"] == []
        assert other_pull["cursor"] == 0 and other_pull["has_more"] is False
        assert other.get("/api/v1/sentences").json()["data"]["total"] == 0
        assert other.get("/api/v1/sentences", params={"include_deleted": True}).json()["data"]["total"] == 0
        assert other.get("/api/v1/notes").json()["data"]["total"] == 0
        assert other.get("/api/v1/notes", params={"include_deleted": True}).json()["data"]["total"] == 0

        # Re-using account A's ids is refused: 409 for upsert, 403 for delete.
        hijack_sentence = other.put("/api/v1/sentences", json={
            "id": sid, "word_id": 2, "pack_id": "CET4", "word_text": "compromise",
            "sentence_en": "Hijacked sentence.",
        })
        assert hijack_sentence.status_code == 409, hijack_sentence.text
        assert hijack_sentence.json()["code"] == 40901
        hijack_note = other.put("/api/v1/notes", json={
            "id": nid, "word_id": 2, "pack_id": "CET4", "word_text": "compromise", "content": "抢注笔记",
        })
        assert hijack_note.status_code == 409, hijack_note.text
        assert hijack_note.json()["code"] == 40901
        assert other.delete(f"/api/v1/sentences/{sid}").status_code == 403
        assert other.delete(f"/api/v1/notes/{nid}").status_code == 403

        # Denied writes leave no trace in B's feed and do not touch A's rows.
        assert other.get("/api/v1/sync/pull", params={"cursor": 0}).json()["data"]["changes"] == []
        assert other.get("/api/v1/sentences").json()["data"]["total"] == 0
        assert other.get("/api/v1/notes").json()["data"]["total"] == 0
        owner_pull = owner.get("/api/v1/sync/pull", params={"cursor": 0}).json()["data"]
        assert [(ch["entity_type"], ch["operation"]) for ch in owner_pull["changes"]] == [
            ("saved_sentence", "upsert"),
            ("word_note", "upsert"),
            ("saved_sentence", "delete"),
            ("word_note", "delete"),
        ]
        owner_tomb = owner.get("/api/v1/sentences", params={"include_deleted": True}).json()["data"]
        assert owner_tomb["total"] == 1 and owner_tomb["items"][0]["id"] == sid
        assert owner.get("/api/v1/sentences").json()["data"]["total"] == 0