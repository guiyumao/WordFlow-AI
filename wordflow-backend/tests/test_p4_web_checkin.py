"""Real account checks with disposable SQLite, compatible with the existing sync feed."""
import os
import unittest
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path
from tempfile import TemporaryDirectory
from uuid import uuid4

if __name__ == "__main__":
    tmp = TemporaryDirectory(prefix="wordflow-checkin-")
    os.environ.update(DATABASE_URL="sqlite:///" + str(Path(tmp.name) / "qa.db"),
                      CLIENT_TOKEN="", LLM_API_KEY="", LLM_WINDOWS_KEY="false")

from fastapi.testclient import TestClient
from app.main import app


class CheckinAcceptance(unittest.TestCase):
    def setUp(self):
        self.client = self.enterContext(TestClient(app))

    def account(self, name=None, platform="web"):
        username = name or "check" + uuid4().hex[:12]
        path = "/login" if name else "/register"
        response = self.client.post("/api/v1/auth" + path, json={
            "username": username, "password": "TestWord9!", "device": {"device_id": uuid4().hex, "platform": platform}})
        self.assertEqual(response.status_code, 200, response.text)
        return username, {"Authorization": "Bearer " + response.json()["data"]["access_token"]}

    def test_web_checkin_idempotent_sync_and_isolation(self):
        user, web = self.account()
        _, android = self.account(user, "android")
        _, other = self.account()
        path = "/api/v1/checkins?tz=Asia%2FShanghai"
        post = "/api/v1/checkins/today?tz=Asia%2FShanghai"
        date = self.client.get(path, headers=web).json()["data"]["today"]
        self.assertEqual(self.client.get(path).status_code, 401)
        self.assertEqual(self.client.get("/api/v1/checkins?tz=garbage", headers=web).status_code, 422)
        with ThreadPoolExecutor(max_workers=3) as pool:
            writes=list(pool.map(lambda _:self.client.post(post,headers=web),range(3)))
        self.assertEqual([x.status_code for x in writes],[200]*3)
        self.assertEqual(len(writes[0].json()["data"]["days"]),7)
        self.assertTrue(self.client.get(path, headers=android).json()["data"]["checked_today"])
        self.assertFalse(self.client.get(path, headers=other).json()["data"]["checked_today"])
        self.assertEqual(self.client.get("/api/v1/sync/status",headers=web).json()["data"]["counts"]["checkins"],1)
        r = self.client.post("/api/v1/sync/push", headers=android, json={"checkins":[{"checkin_date":date}]})
        self.assertEqual(r.status_code, 200, r.text)
        feed=self.client.get("/api/v1/sync/pull",headers=android).json()["data"]
        self.assertEqual(len(feed["changes"]),1)
        self.assertEqual(feed["changes"][0]["entity_type"],"checkin")


if __name__ == "__main__":
    unittest.main()
