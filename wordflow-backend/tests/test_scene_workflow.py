"""Actual HTTP route integration tests using isolated users/SQLite via tests/conftest.py."""
from fastapi.testclient import TestClient
from app.database.session import SessionLocal
from app.main import app
from app.models.all_models import UserModel
from tests.auth_helpers import register


def role(client, value):
    person = register(client)
    # Role setup only inside the disposable test DB. All behavior under test goes through HTTP.
    key = person.data["user"]["id"]
    with SessionLocal() as db:
        db.get(UserModel, key).role = value
        db.commit()
    return person


def example(word):
    return dict(target=word, phrase="label the " + word, meaning="给物品贴标签", scene="整理清单",
                first="Please label the " + word + " before the doors open.", firstZh="开门前请贴好标签。",
                second="We label the " + word + " so the next shift can find them.", secondZh="我们贴上标签，方便下一班查找。",
                tip="用 label 作及物动词，表示给某物贴标签。")


def action(person, row, name, **kw):
    return person.post(f"/api/v1/admin/scenes/{row['id']}/{name}", json={"revision": row["revision"], **kw})


def data(resp):
    assert resp.status_code == 200, resp.text
    return resp.json()["data"]


def test_published_snapshots_remain_private_until_release_and_rollback_is_audited():
    with TestClient(app) as client:
        student, writer, reviewer = (role(client, x) for x in ("student", "content_editor", "reviewer"))
        old = example("folders")
        row = data(writer.post("/api/v1/admin/scenes", json={"content": old}))
        path = f"/api/v1/admin/scenes/{row['id']}"
        public = f"/api/v1/scenes/{row['id']}"
        assert data(student.get("/api/v1/scenes?q=label%20the%20folders"))["total"] == 0
        assert student.get(public).status_code == 404
        assert writer.post("/api/v1/admin/scenes", json={"content": old}).status_code == 409
        assert reviewer.patch(path, json={"revision": row["revision"], "content": old}).status_code == 403
        submitted = data(action(writer, row, "submit"))
        assert action(writer, submitted, "approve").status_code == 403
        assert action(reviewer, submitted, "reject", reason=" ").status_code == 422
        rejected = data(action(reviewer, submitted, "reject", reason="请说明搭配用法"))
        draft = data(writer.patch(path, json={"revision": rejected["revision"], "content": old}))
        submitted = data(action(writer, draft, "submit"))
        approved = data(action(reviewer, submitted, "approve"))
        assert student.get(public).status_code == 404
        first = data(action(reviewer, approved, "publish"))
        assert action(reviewer, approved, "publish").status_code == 409
        detail = data(student.get(public))
        assert (detail["id"], detail["version"], detail["content"]) == (row["id"], 1, old)
        assert isinstance(detail["published_at"], int) and detail["published_at"] > 0
        new = {**old, "meaning": "为文件夹标记编号"}
        draft = data(writer.patch(path, json={"revision": first["revision"], "content": new}))
        assert data(student.get(public))["content"] == old
        assert data(student.get("/api/v1/scenes?q=为文件夹标记编号"))["total"] == 0
        assert data(reviewer.get("/api/v1/admin/scenes?q=为文件夹标记编号&status=draft"))["total"] == 1
        submitted = data(action(writer, draft, "submit"))
        approved = data(action(reviewer, submitted, "approve"))
        second = data(action(reviewer, approved, "publish"))
        assert data(student.get(public))["content"] == new
        assert action(reviewer, second, "rollback", version=900, reason="恢复首版").status_code == 422
        third = data(action(reviewer, second, "rollback", version=1, reason="检索口径改回首版"))
        assert third["published_version"] == 3
        restored = data(student.get(public))
        assert (restored["id"], restored["version"], restored["content"]) == (row["id"], 3, old)
        releases = data(reviewer.get(path + "/versions"))["items"]
        assert [x["version"] for x in releases] == [3, 2, 1]
        assert releases[0]["restored_from"] == 1
        assert releases[1]["content"] == new
        audit = data(reviewer.get(path + "/audit"))["items"]
        assert audit[0]["reason"] == "检索口径改回首版"
        assert (audit[0]["from_version"], audit[0]["to_version"]) == (2, 3)
        assert audit[0]["actor_id"] == reviewer.data["user"]["id"]
        assert audit[-1]["actor_id"] == writer.data["user"]["id"]
        assert len({a["revision"] for a in audit}) == len(audit) == third["revision"]


def test_roles_own_submissions_conflicts_and_validation():
    with TestClient(app) as client:
        admin, other_editor, reviewer, student = (role(client, x) for x in ("admin", "content_editor", "reviewer", "student"))
        assert client.get("/api/v1/admin/scenes").status_code == 401
        assert student.get("/api/v1/admin/scenes").status_code == 403
        original = example("crates")
        assert student.post("/api/v1/admin/scenes", json={"content": original}).status_code == 403
        assert reviewer.post("/api/v1/admin/scenes", json={"content": original}).status_code == 403
        assert admin.post("/api/v1/admin/scenes", json={"content": {**original, "second": original["first"]}}).status_code == 422
        assert admin.post("/api/v1/admin/scenes", json={"content": {**original, "source": "licensed_corpus"}}).status_code == 422
        row = data(admin.post("/api/v1/admin/scenes", json={"content": original}))
        path = f"/api/v1/admin/scenes/{row['id']}"
        assert other_editor.patch(path, json={"revision": 1, "content": original}).status_code == 403
        assert action(other_editor, row, "submit").status_code == 403
        assert student.get(path + "/audit").status_code == 403
        changed = data(admin.patch(path, json={"revision": 1, "content": original}))
        assert admin.patch(path, json={"revision": 1, "content": original}).status_code == 409
        assert action(admin, row, "submit").status_code == 409
        submitted = data(action(admin, changed, "submit"))
        assert action(admin, submitted, "approve").status_code == 403
        assert action(admin, submitted, "reject", reason="示例").status_code == 403
        approved = data(action(reviewer, submitted, "approve"))
        first = data(action(reviewer, approved, "publish"))
        assert first["published_version"] == 1
        assert data(student.get("/api/v1/scenes?q=%25"))["total"] == 0
        assert data(student.get("/api/v1/scenes?q=label%20the%20crates"))["total"] == 1

def test_unpublish_hides_release_from_learners_and_relist_restores_same_version():
    """P10: 下架/重新上架不改版本号、不删历史；列表与详情同步隐藏/恢复；审计留痕。"""
    with TestClient(app) as client:
        student, writer, reviewer, admin = (role(client, x) for x in ("student", "content_editor", "reviewer", "admin"))
        old = example("trays")
        row = data(writer.post("/api/v1/admin/scenes", json={"content": old}))
        path = f"/api/v1/admin/scenes/{row['id']}"
        public = f"/api/v1/scenes/{row['id']}"
        submitted = data(action(writer, row, "submit"))
        approved = data(action(reviewer, submitted, "approve"))
        live = data(action(reviewer, approved, "publish"))
        assert data(student.get("/api/v1/scenes?q=label%20the%20trays"))["total"] == 1
        item = data(student.get("/api/v1/scenes?q=label%20the%20trays"))["items"][0]
        assert (item["id"], item["version"]) == (row["id"], 1) and item["published_at"] > 0

        # Only reviewers/admins may take a scene down; a reason is mandatory and audited.
        assert action(writer, live, "unpublish", reason="x").status_code == 403
        assert action(reviewer, live, "unpublish").status_code == 422
        offline = data(action(reviewer, live, "unpublish", reason="配图与例句不符，先下架"))
        assert offline["status"] == "offline" and offline["published_version"] == 1
        assert data(student.get("/api/v1/scenes?q=label%20the%20trays"))["total"] == 0
        assert all(i["id"] != row["id"] for i in data(student.get("/api/v1/scenes?limit=200"))["items"])
        assert student.get(public).status_code == 404
        # An offline scene cannot be edited or published until it is re-listed.
        assert reviewer.patch(path, json={"revision": offline["revision"], "content": old}).status_code == 403
        assert writer.patch(path, json={"revision": offline["revision"], "content": old}).status_code == 409
        assert action(reviewer, offline, "publish").status_code == 409

        listed = data(action(reviewer, offline, "relist"))
        assert listed["status"] == "published" and listed["published_version"] == 1
        back = data(student.get(public))
        assert (back["id"], back["version"], back["content"]) == (row["id"], 1, old)
        assert data(student.get("/api/v1/scenes?q=label%20the%20trays"))["total"] == 1
        assert len(data(admin.get(path + "/versions"))["items"]) == 1
        assert action(reviewer, listed, "relist").status_code == 409
        trail = data(admin.get(path + "/audit"))["items"]
        assert [a["action"] for a in trail[:2]] == ["relist", "unpublish"]
        assert trail[1]["reason"] == "配图与例句不符，先下架"
        assert (trail[1]["from_status"], trail[1]["to_status"]) == ("published", "offline")

        # Rollback still works after a re-list and hides nothing by accident.
        edited = data(writer.patch(path, json={"revision": listed["revision"], "content": {**old, "tip": "换一个提示"}}))
        submitted = data(action(writer, edited, "submit"))
        approved = data(action(reviewer, submitted, "approve"))
        second = data(action(reviewer, approved, "publish"))
        rolled = data(action(reviewer, second, "rollback", version=1, reason="回到首版"))
        assert rolled["published_version"] == 3
        assert data(student.get(public))["content"] == old
