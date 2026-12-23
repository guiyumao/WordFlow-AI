"""Seed isolated P13/P14 local-QA accounts (never use on shared/production DB).

Usage: WF_QA_PASSWORD=... python tools/p13_qa_seed.py <api_base> <sqlite_path> <out_json>
"""
from __future__ import annotations

import json
import os
import sqlite3
import sys
import urllib.request

API = sys.argv[1].rstrip("/")
DB = sys.argv[2]
OUT = sys.argv[3]
PASSWORD = os.environ["WF_QA_PASSWORD"]
DEVICE = {"device_id": "qa-p13-seed", "device_name": "local-qa", "platform": "web", "app_version": "1.3.0"}


def post(path: str, body: dict) -> dict:
    req = urllib.request.Request(API + path, data=json.dumps(body).encode(), headers={"Content-Type": "application/json"})
    with urllib.request.urlopen(req, timeout=10) as r:
        return json.loads(r.read().decode())["data"]


def register(name: str) -> str:
    d = post("/auth/register", {"username": name, "password": PASSWORD, "device": DEVICE})
    return d["user"]["id"]


accounts = {}
roles = {"admin": "admin", "editor": "content_editor", "reviewer": "reviewer", "student": "student", "other": "student"}
for key, role in roles.items():
    username = f"qa_p13_{key}_13"
    try:
        uid = register(username)
    except Exception:
        d = post("/auth/login", {"username": username, "password": PASSWORD, "device": DEVICE})
        uid = d["user"]["id"]
    accounts[key] = {"username": username, "id": uid, "role": role}

con = sqlite3.connect(DB)
for a in accounts.values():
    con.execute("update users set role=? where id=?", (a["role"], a["id"]))
con.commit()
con.close()
with open(OUT, "w", encoding="utf-8") as f:
    json.dump({"password": PASSWORD, "accounts": accounts}, f)
print("seeded", sorted(accounts))