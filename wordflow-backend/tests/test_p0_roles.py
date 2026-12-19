"""HTTP acceptance using real logins; no dependency overrides or external services."""
import os
import unittest
import uuid
from pathlib import Path
from tempfile import TemporaryDirectory

# pytest uses conftest.py; direct execution explicitly provisions a throwaway database.
if __name__ == "__main__":
    _temp = TemporaryDirectory(prefix="wordflow-role-acceptance-")
    os.environ.update(DATABASE_URL="sqlite:///" + str(Path(_temp.name) / "isolated.db"),
                      WF_TEST_DATABASE_URL="", CLIENT_TOKEN="", LLM_API_KEY="", LLM_WINDOWS_KEY="false")

from alembic import command
from alembic.config import Config
from fastapi.testclient import TestClient
from sqlalchemy import create_engine, select
from app.main import app
from app.database.session import SessionLocal
from app.models.all_models import AccountRoleAuditModel, UserModel
from app.services.account_roles import assign_role
from tools.bootstrap_first_admin import bootstrap

BASE = "/api/v1/"


class RoleHTTPAcceptance(unittest.TestCase):
    def setUp(self):
        self.client = self.enterContext(TestClient(app))

    def register(self, username=None, **extras):
        name = username or "t" + uuid.uuid4().hex[:12]
        body = {"username": name, "password": "TestWord9!", "device": {"device_id": "unit"}}
        return self.client.post(BASE + "auth/register", json={**body, **extras})

    def account(self):
        self.response = self.register()
        self.assertEqual(self.response.status_code, 200, self.response.text)
        return self.response.json()["data"]

    def req(self, http, path, data, **kwargs):
        return self.client.request(http, BASE + path,
            headers={"Authorization": "Bearer " + data["access_token"]}, **kwargs)

    def operator(self):
        # Disposable fixture only; operator command tested independently.
        data = self.account()
        with SessionLocal() as db:
            user = db.get(UserModel, data["user"]["id"])
            assign_role(db, user, "admin", "test fixture", actor_id=None, source="operator")
            db.commit()
        return data

    def test_registration_privilege_and_legacy_login_contract(self):
        for key, value in [("role", "admin"), ("is_admin", True)]:
            self.assertEqual(self.register(**{key: value}).status_code, 422)
        data = self.account()
        self.assertEqual((data["user"]["role"], data["user"]["is_admin"]), ("student", False))
        for action in ["auth/me", "admin/users"]:
            self.assertEqual(self.client.get(BASE + action).status_code, 401)
        self.assertEqual(self.req("GET", "admin/users", data).status_code, 403)
        self.assertEqual(self.req("GET", "auth/me", data).json()["data"]["user"]["role"], "student")
        r = self.client.post(BASE + "auth/login", json={"username": data["user"]["username"],
            "password": "TestWord9!", "device": {"device_id": "unit-web", "platform": "web"}})
        self.assertEqual(r.status_code, 200)
        self.assertEqual(r.json()["data"]["user"]["role"], "student")

    def test_role_transitions_immediate_and_audited(self):
        admin, target = self.operator(), self.account()
        target_id = target["user"]["id"]
        path = "admin/users/" + target_id + "/role"
        role = lambda who, value: self.req("PATCH", path, who, json={"role": value, "reason": "curriculum team"})
        self.assertEqual(role(target, "reviewer").status_code, 403)
        self.assertEqual(role(admin, "owner").status_code, 422)
        self.assertEqual(self.req("PATCH", path, admin, json={"role":"reviewer","reason":" "}).status_code, 422)
        for value in ("content_editor", "reviewer", "admin", "student"):
            r = role(admin, value)
            self.assertEqual(r.status_code, 200, r.text)
            self.assertTrue(r.json()["data"]["changed"])
            self.assertFalse(role(admin, value).json()["data"]["changed"])
            user = self.req("GET", "auth/me", target).json()["data"]["user"]
            self.assertEqual((user["role"], user["is_admin"]), (value, value == "admin"))
            self.assertEqual(self.req("GET", "admin/users", target).status_code, 200 if value == "admin" else 403)
        with SessionLocal() as db:
            rows = db.scalars(select(AccountRoleAuditModel).where(AccountRoleAuditModel.subject_id == target_id)
                              .order_by(AccountRoleAuditModel.id)).all()
            self.assertEqual([r.new_role for r in rows], ["content_editor", "reviewer", "admin", "student"])
            self.assertTrue(all(r.actor_id == admin["user"]["id"] and r.reason == "curriculum team" for r in rows))
        own = self.req("PATCH", "admin/users/" + admin["user"]["id"] + "/role", admin,
                       json={"role":"student", "reason":"test"})
        self.assertEqual(own.status_code, 409)

    def test_refresh_logout_revocation(self):
        data = self.account()
        refresh = lambda tok, dev: self.client.post(BASE + "auth/refresh", json={
            "refresh_token": tok, "device": {"device_id": dev}})
        renewed = refresh(data["refresh_token"], "legacy-regenerated-id")
        self.assertEqual(renewed.status_code, 200)
        renewed = renewed.json()["data"]
        self.assertEqual(renewed["user"]["role"], "student")
        devices = self.req("GET", "auth/devices", renewed).json()["data"]
        self.assertEqual({row["device_id"] for row in devices}, {"unit"})
        self.assertEqual(self.req("POST", "auth/logout", renewed, json={}).status_code, 200)
        self.assertEqual(self.req("GET", "auth/me", renewed).status_code, 401)
        self.assertEqual(refresh(renewed["refresh_token"], "unit").status_code, 401)

    def test_admin_revoke_is_per_account(self):
        admin, target, other = self.operator(), self.account(), self.account()
        self.assertEqual(self.req("POST","admin/users/"+target["user"]["id"]+"/revoke-sessions",admin).status_code,200)
        self.assertEqual(self.req("GET","auth/me",target).status_code,401)
        self.assertEqual(self.req("GET","auth/me",other).status_code,200)


class RoleMigrationAcceptance(unittest.TestCase):
    def test_legacy_backfill_downgrade_and_bootstrap(self):
        from sqlalchemy.orm import Session
        with TemporaryDirectory() as temp:
            eng = create_engine("sqlite:///" + str(Path(temp) / "legacy.db"))
            try:
                config = Config(str(Path(__file__).resolve().parents[1]/"alembic.ini"))
                with eng.begin() as cn:
                    config.attributes["connection"] = cn
                    command.upgrade(config, "0006")
                    for name, flag in (("legacyadmin",1),("regular",0)):
                        cn.exec_driver_sql("INSERT INTO users(id,username,password_hash,status,is_admin,created_at,updated_at) VALUES(?,?,'dummy','active',?,CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)",(name,name,flag))
                    command.upgrade(config, "0007")
                    self.assertEqual(dict(cn.exec_driver_sql("SELECT username, role FROM users").all()),
                                     {"legacyadmin":"admin","regular":"student"})
                with Session(eng) as db:
                    with self.assertRaisesRegex(ValueError,"already exists"):
                        bootstrap(db,"regular","test")
                    db.rollback()
                    db.get(UserModel,"legacyadmin").status="disabled"
                    db.commit()
                    bootstrap(db,"regular","first administrator after migration")
                    self.assertEqual(db.get(UserModel,"regular").role,"admin")
                    audit=db.scalars(select(AccountRoleAuditModel)).one()
                    self.assertEqual((audit.source,audit.actor_id,audit.subject_id),("operator",None,"regular"))
                with eng.begin() as cn:
                    config.attributes["connection"]=cn
                    command.downgrade(config,"0006")
                    self.assertTrue(cn.exec_driver_sql("SELECT is_admin FROM users WHERE username='regular'").scalar_one())
            finally:
                eng.dispose()


if __name__ == "__main__":
    unittest.main(verbosity=2)
