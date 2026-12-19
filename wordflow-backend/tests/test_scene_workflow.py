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
        assert data(student.get(public)) == {"id": row["id"], "version": 1, "content": old}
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
        assert data(student.get(public)) == {"id": row["id"], "version": 3, "content": old}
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
