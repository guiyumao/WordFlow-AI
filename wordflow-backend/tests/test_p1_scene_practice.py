"""Web/Android protocol compatibility, isolation and idempotent replay."""
import os
import time
import unittest
from pathlib import Path
from tempfile import TemporaryDirectory
from uuid import uuid4

if __name__ == "__main__":
    temp = TemporaryDirectory(prefix="wordflow-p1-")
    os.environ.update(DATABASE_URL="sqlite:///" + str(Path(temp.name) / "p1.db"),
                      CLIENT_TOKEN="", LLM_API_KEY="", LLM_WINDOWS_KEY="false")

from fastapi.testclient import TestClient
from sqlalchemy import func, select
from app.main import app
from app.database.session import SessionLocal
from app.models.scene_practice import ScenePracticeModel

API = "/api/v1/"


class ScenePracticeAcceptance(unittest.TestCase):
    def setUp(self):
        self.client = self.enterContext(TestClient(app))
        self.credentials = {"username": "p1" + uuid4().hex[:14], "password": "TestWord9!"}

    def auth(self, platform, method):
        res = self.client.post(API + "auth/" + method, json={
            **self.credentials, "device": {"device_id": "device-" + platform, "platform": platform}})
        self.assertEqual(res.status_code, 200, res.text)
        return {"Authorization": "Bearer " + res.json()["data"]["access_token"]}

    def sample(self, **overrides):
        return {"id": str(uuid4()), "scene_key": "wind|wind the cable", "target": "wind",
                "phrase": "wind the cable", "first_independent": True, "second_independent": False,
                "completed_at": int(time.time()*1000), **overrides}

    def test_bidirectional_isolation_idempotence_and_no_fsrs_write(self):
        web, android = self.auth("web", "register"), self.auth("android", "login")
        before = self.client.get(API + "sync/status", headers=web).json()["data"]
        post = lambda user, data: self.client.post(API+"scene-practice", headers=user, json=data)
        get = lambda user, params={}: self.client.get(API+"scene-practice", headers=user, params=params).json()["data"]
        a, b = self.sample(completed_at=int(time.time()*1000)-1000), self.sample(phrase="wind the watch")
        self.assertEqual(post(web, a).json()["data"], {**a, "platform": "web"})
        self.assertEqual(get(android)["items"], [{**a, "platform": "web"}])
        self.assertEqual(post(android, b).json()["data"], {**b, "platform": "android"})
        self.assertEqual(get(web, {"limit": 1}), {"items": [{**b, "platform": "android"}], "total": 2})
        self.assertEqual(get(web, {"limit": 1, "offset": 1})["items"], [{**a, "platform": "web"}])
        self.assertEqual(post(web, a).status_code, 200)
        self.assertEqual(post(web, {**a, "second_independent": True}).status_code, 409)
        self.assertEqual(get(web)["total"], 2)
        after = self.client.get(API + "sync/status", headers=android).json()["data"]
        self.assertEqual({k: v for k, v in before.items() if k != "server_time"},
                         {k: v for k, v in after.items() if k != "server_time"})
        self.credentials["username"] = "p1" + uuid4().hex[:14]
        other = self.auth("android", "register")
        self.assertEqual(get(other), {"items": [], "total": 0})
        self.assertEqual(post(other, a).status_code, 200)
        self.assertEqual(get(other)["total"], 1)
        self.assertEqual(get(web)["total"], 2)
        self.assertEqual(self.client.get(API+"scene-practice").status_code, 401)
        self.assertEqual(post(web, {**a, "first_independent": 1}).status_code, 422)
        self.assertEqual(post(web, self.sample(completed_at=int(time.time()*1000)+172800000)).status_code, 400)

    def test_purge_removes_history(self):
        web = self.auth("web", "register")
        draft = self.sample()
        self.assertEqual(self.client.post(API+"scene-practice", headers=web, json=draft).status_code, 200)
        self.assertEqual(self.client.delete(API+"auth/account?purge_data=true", headers=web).status_code, 200)
        self.assertEqual(self.client.get(API+"scene-practice", headers=web).status_code, 401)
        with SessionLocal() as db:
            self.assertEqual(db.scalar(select(func.count()).select_from(ScenePracticeModel)
                                      .where(ScenePracticeModel.id == draft["id"])), 0)


if __name__ == "__main__":
    unittest.main()
