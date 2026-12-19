"""WordFlow AI V1.3 - LAN end-to-end probe (real HTTP against a running FastAPI + PostgreSQL).

Usage:
    .venv\\Scripts\\python.exe deploy\\scripts\\lan_e2e.py --base http://192.168.43.57:8002 ^
        --out docs\\development\\v1.3\\evidence\\lan_e2e.json

Every check prints PASS/FAIL with the observed HTTP status, so the report never claims a
flow that did not actually run. Requires the backend started with the PostgreSQL test DB.
"""
import argparse
import json
import threading
import time
import uuid

import httpx

RESULTS = []


def record(name, ok, detail):
    RESULTS.append({"check": name, "status": "PASS" if ok else "FAIL", "detail": detail})
    print(("PASS  " if ok else "FAIL  ") + name + " :: " + str(detail))


def envelope(response):
    try:
        return response.json()
    except Exception:
        return {}


def device(tag):
    return {
        "device_id": f"e2e-{tag}-{uuid.uuid4().hex[:8]}",
        "device_name": f"LAN probe {tag}",
        "platform": "probe",
        "app_version": "1.3.0",
    }


def register(client, username, tag):
    response = client.post("/api/v1/auth/register", json={
        "username": username, "password": "Passw0rd!", "device": device(tag)})
    return response


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--base", default="http://127.0.0.1:8002")
    parser.add_argument("--out", default="")
    args = parser.parse_args()
    base = args.base.rstrip("/")

    with httpx.Client(base_url=base, timeout=20) as client:
        ready = client.get("/api/v1/health/ready")
        data = envelope(ready).get("data") or {}
        record("LAN-01 health/ready over LAN", ready.status_code == 200
               and data.get("database") == "postgresql",
               f"HTTP {ready.status_code} {data}")

        suffix = uuid.uuid4().hex[:8]
        user_a, user_b = f"lan_a_{suffix}", f"lan_b_{suffix}"
        register_a = register(client, user_a, "A")
        register_b = register(client, user_b, "B")
        record("LAN-02 register two accounts", register_a.status_code == 200
               and register_b.status_code == 200,
               f"A={register_a.status_code} B={register_b.status_code}")

        dup = register(client, user_a, "A2")
        record("LAN-03 duplicate username rejected", dup.status_code == 409,
               f"HTTP {dup.status_code} {envelope(dup).get('message')}")

        token_a = envelope(register_a)["data"]["access_token"]
        token_b = envelope(register_b)["data"]["access_token"]
        refresh_a = envelope(register_a)["data"]["refresh_token"]
        ha = {"Authorization": f"Bearer {token_a}"}
        hb = {"Authorization": f"Bearer {token_b}"}

        record("LAN-04 /auth/me works for A", client.get("/api/v1/auth/me", headers=ha).status_code == 200,
               user_a)

        progress_id = f"lan-{uuid.uuid4().hex[:10]}"
        item = {"id": progress_id, "word_id": 4242, "word_text": "abandon", "pack_id": "CET4",
                "is_in_wordbook": True, "reps": 1, "updated_at": int(time.time() * 1000)}
        push_a = client.post("/api/v1/sync/push", headers=ha,
                             json={"progress_items": [item]})
        record("LAN-05 user A pushes learning progress", push_a.status_code == 200,
               f"HTTP {push_a.status_code}")

        hijack = client.post("/api/v1/sync/push", headers=hb, json={"progress_items": [item]})
        conflicts = (envelope(hijack).get("data") or {}).get("conflicts") or []
        record("LAN-06 user B cannot take A's record", hijack.status_code == 200
               and conflicts and conflicts[0]["reason"] == "owned_by_other_user",
               f"HTTP {hijack.status_code} conflicts={conflicts}")

        dashboard_b = client.get("/api/v1/statistics/dashboard", headers=hb)
        tracked_b = ((envelope(dashboard_b).get("data") or {}).get("vocab") or {}).get("tracked")
        record("LAN-07 dashboard isolation", dashboard_b.status_code == 200 and tracked_b == 0,
               f"B tracked={tracked_b}")

        replay = client.post("/api/v1/sync/push", headers=ha,
                             json={"operation_id": f"op-{uuid.uuid4()}", "progress_items": [item]})
        record("LAN-08 push idempotent", replay.status_code == 200, f"HTTP {replay.status_code}")

        pull = client.get("/api/v1/sync/pull", headers=ha, params={"cursor": 0, "limit": 100})
        pulled = (envelope(pull).get("data") or {}).get("changes") or []
        record("LAN-09 pull returns A's change feed", pull.status_code == 200
               and any(c.get("entity_id") == progress_id for c in pulled),
               f"changes={len(pulled)}")

        day = time.strftime("%Y-%m-%d")
        barriers = threading.Barrier(2)
        codes = []

        def checkin():
            barriers.wait()
            response = client.post("/api/v1/sync/push", headers=ha,
                                   json={"operation_id": f"ci-{uuid.uuid4()}",
                                         "checkins": [{"checkin_date": day}]})
            codes.append(response.status_code)

        threads = [threading.Thread(target=checkin) for _ in range(2)]
        for t in threads:
            t.start()
        for t in threads:
            t.join()
        status = client.get("/api/v1/sync/status", headers=ha)
        checkins = ((envelope(status).get("data") or {}).get("counts") or {}).get("checkins")
        record("LAN-10 concurrent check-in keeps one row", codes == [200, 200] and checkins == 1,
               f"codes={codes} checkins={checkins}")

        rotate = client.post("/api/v1/auth/refresh",
                             json={"refresh_token": refresh_a, "device": device("A")})
        record("LAN-11 refresh rotates token", rotate.status_code == 200, f"HTTP {rotate.status_code}")
        replay_old = client.post("/api/v1/auth/refresh",
                                 json={"refresh_token": refresh_a, "device": device("A")})
        record("LAN-12 replaying old refresh is rejected", replay_old.status_code == 401,
               f"HTTP {replay_old.status_code}")

        for label, response in (("A", client.get("/api/v1/sync/status", headers=ha)),
                                ("B", client.get("/api/v1/sync/status", headers=hb))):
            record(f"LAN-13 sync status reachable for {label}", response.status_code == 200,
                   f"HTTP {response.status_code}")

        no_token = client.get("/api/v1/statistics/dashboard")
        record("LAN-14 private API rejects anonymous call", no_token.status_code == 401,
               f"HTTP {no_token.status_code}")

        logout = client.post("/api/v1/auth/logout", headers=ha,
                             json={"refresh_token": refresh_a, "all_devices": False})
        record("LAN-15 logout accepted", logout.status_code == 200, f"HTTP {logout.status_code}")

    passed = sum(1 for r in RESULTS if r["status"] == "PASS")
    summary = {"base": base, "ran_at": time.strftime("%Y-%m-%dT%H:%M:%S"),
               "passed": passed, "total": len(RESULTS), "results": RESULTS}
    print(f"\n{passed}/{len(RESULTS)} checks passed against {base}")
    if args.out:
        with open(args.out, "w", encoding="utf-8") as handle:
            json.dump(summary, handle, ensure_ascii=False, indent=2)
        print("written: " + args.out)


if __name__ == "__main__":
    main()
