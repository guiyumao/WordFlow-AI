"""P15-08 隔离迁移演练：0008→备份→注入迁移失败→恢复备份→重新升级 head，核对行数/版本/完整性。

只操作临时 SQLite 副本，不连接任何真实数据库。
"""
from __future__ import annotations

import json
import os
import shutil
import sqlite3
import subprocess
import sys
from datetime import datetime, timezone
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
BACKEND = ROOT / "wordflow-backend"
OUT = ROOT / "docs" / "acceptance" / "P15"
PYTHON = BACKEND / ".venv" / "Scripts" / "python.exe"
WORK = BACKEND / "_p15_mig"


def env() -> dict:
    e = os.environ.copy()
    e.update({"APP_ENV": "test", "LLM_API_KEY": "", "CLOUDBASE_API_KEY": "", "CLOUDBASE_ENV_ID": "", "LLM_WINDOWS_KEY": "false"})
    return e


def run(args, db: Path, cwd: Path = BACKEND):
    e = env()
    e["DATABASE_URL"] = "sqlite:///" + db.as_posix()
    return subprocess.run([str(a) for a in args], cwd=str(cwd), env=e, capture_output=True, text=True, timeout=120)


def counts(db: Path) -> dict:
    with sqlite3.connect(db) as c:
        tables = [r[0] for r in c.execute("select name from sqlite_master where type='table' and name not like 'sqlite_%' order by name")]
        rev = c.execute("select version_num from alembic_version").fetchone()[0] if "alembic_version" in tables else None
        return {"revision": rev, "counts": {t: c.execute(f'select count(*) from "{t}"').fetchone()[0] for t in tables}}


def main() -> int:
    if WORK.exists():
        shutil.rmtree(WORK)
    WORK.mkdir(parents=True)
    source = OUT / "dr" / "backup" / "db" / "wordflow.db"
    if not source.is_file():
        print("ERROR: 请先运行 p15_e2e.py 生成 docs/acceptance/P15/dr/backup/db/wordflow.db")
        return 2
    db = WORK / "source.db"
    shutil.copy2(source, db)
    details = {}
    # 1) 降到 0008 模拟待迁移旧版本
    d = run([PYTHON, "-m", "alembic", "downgrade", "0008"], db)
    before = counts(db) if d.returncode == 0 else {}
    details["downgrade_0008_rc"] = d.returncode
    details["before_revision"] = before.get("revision")
    # 2) 迁移前备份（隔离目录）
    backup = OUT / "dr" / "migration-backup"
    if backup.exists():
        shutil.rmtree(backup)
    b = run([PYTHON, "tools/p15_dr.py", "backup", "--db", str(db), "--out", str(backup)], db)
    details["prebackup_rc"] = b.returncode
    details["backup_manifest_revision"] = json.loads((backup / "manifest.json").read_text(encoding="utf-8"))["db"]["alembic_revision"] if b.returncode == 0 else None
    # 3) 注入故障：同名视图导致 0009 迁移失败
    with sqlite3.connect(db) as c:
        c.execute("CREATE VIEW IF NOT EXISTS scene_practice_events AS SELECT 1 AS poison")
        c.commit()
    fail = run([PYTHON, "-m", "alembic", "upgrade", "head"], db)
    after_fail = counts(db)
    details["failed_upgrade_rc"] = fail.returncode
    details["failed_upgrade_revision"] = after_fail.get("revision")
    details["failed_upgrade_tail"] = (fail.stderr or fail.stdout or "").strip().splitlines()[-1][:240] if (fail.stderr or fail.stdout) else ""
    # 4) 恢复迁移前备份到新目录并升级 head
    restore_dir = WORK / "restored"
    r = run([PYTHON, "tools/p15_dr.py", "restore", "--backup", str(backup), "--target", str(restore_dir)], db)
    restored = counts(restore_dir / "db" / "wordflow.db") if r.returncode == 0 else {}
    details["restore_rc"] = r.returncode
    details["restored_revision"] = restored.get("revision")
    details["counts_match_before"] = restored.get("counts") == before.get("counts")
    up = run([PYTHON, "-m", "alembic", "upgrade", "head"], restore_dir / "db" / "wordflow.db")
    final = counts(restore_dir / "db" / "wordflow.db") if up.returncode == 0 else {}
    details["clean_upgrade_rc"] = up.returncode
    details["final_revision"] = final.get("revision")
    # 5) 备份失败路径：源库不存在时必须非 0 且不创建半成品目录
    bad_out = WORK / "bad_backup"
    bad = run([PYTHON, "tools/p15_dr.py", "backup", "--db", str(WORK / "missing.db"), "--out", str(bad_out)], db)
    details["backup_missing_db_rc"] = bad.returncode
    details["bad_backup_dir_created"] = bad_out.exists()
    ok = (d.returncode == 0 and before.get("revision") == "0008" and b.returncode == 0
          and details["backup_manifest_revision"] == "0008" and fail.returncode != 0
          and r.returncode == 0 and details["restored_revision"] == "0008"
          and details["counts_match_before"] and up.returncode == 0 and final.get("revision") not in (None, "0008")
          and bad.returncode != 0 and not bad_out.exists())
    result = {"id": "P15-08", "status": "PASS" if ok else "FAIL",
              "title": "数据库迁移前备份、注入失败、恢复备份并重新升级 head（隔离 SQLite 副本）",
              "detail": json.dumps(details, ensure_ascii=False)}
    (OUT / "migration-results.json").write_text(json.dumps({"generated_at": datetime.now(timezone.utc).isoformat(), "result": result, "details": details}, ensure_ascii=False, indent=2), encoding="utf-8")
    print(f"[{result['status']}] P15-08 {result['title']}: {result['detail']}")
    return 0 if ok else 1


if __name__ == "__main__":
    raise SystemExit(main())