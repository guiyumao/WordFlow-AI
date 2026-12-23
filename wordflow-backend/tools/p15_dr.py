r"""P15 本地 SQLite + 文件数据灾备脚本（仅用于隔离验证，不连接远端数据库）。

用法:
  python tools/p15_dr.py backup --db .\_qa.db --data-dir _p13_qa_data --data-dir _p14_qa_data --out ..\outputs\P15\dr\backup
  python tools/p15_dr.py restore --backup ..\outputs\P15\dr\backup --target ..\outputs\P15\dr\restore
  python tools/p15_dr.py verify --target ..\outputs\P15\dr\restore
  python tools/p15_dr.py inspect --db .\_qa.db

约束:
- 只接受本地 SQLite 文件，拒绝 URL/远端连接；
- 备份不包含 .env、日志、*_qa 凭证文件；默认清空会话/设备/登录日志等敏感表（保留用户与业务数据）；
- 不提供伪加密：生产备份必须落盘前由操作系统/数据库/对象存储 KMS 加密（见 P15 文档）。
"""
from __future__ import annotations

import argparse
import hashlib
import json
import shutil
import sqlite3
import sys
from datetime import datetime, timezone
from pathlib import Path

SENSITIVE_TABLE_PATTERNS = ("auth_session", "login_log", "user_device", "device_token", "push_token", "token_usage", "llm_usage")


def sha256_file(path: Path) -> str:
    h = hashlib.sha256()
    with path.open("rb") as f:
        for chunk in iter(lambda: f.read(1024 * 1024), b""):
            h.update(chunk)
    return h.hexdigest()


def sqlite_tables(conn: sqlite3.Connection) -> list[str]:
    return [r[0] for r in conn.execute("select name from sqlite_master where type='table' and name not like 'sqlite_%' order by name")]


def sqlite_snapshot(src: Path, dst: Path, redact: bool) -> dict:
    dst.parent.mkdir(parents=True, exist_ok=True)
    src_conn = sqlite3.connect(f"file:{src}?mode=ro", uri=True, timeout=30)
    dst_conn = sqlite3.connect(dst)
    try:
        src_conn.backup(dst_conn)
    finally:
        src_conn.close()
    dst_conn.row_factory = sqlite3.Row
    cleared = []
    if redact:
        for table in sqlite_tables(dst_conn):
            low = table.lower()
            if any(p in low for p in SENSITIVE_TABLE_PATTERNS):
                dst_conn.execute(f'delete from "{table}"')
                cleared.append(table)
        dst_conn.commit()
    dst_conn.execute("vacuum")
    integrity = dst_conn.execute("pragma integrity_check").fetchone()[0]
    fk = [tuple(r) for r in dst_conn.execute("pragma foreign_key_check")]
    counts = {t: dst_conn.execute(f'select count(*) from "{t}"').fetchone()[0] for t in sqlite_tables(dst_conn)}
    indexes = dst_conn.execute("select count(*) from sqlite_master where type='index' and name not like 'sqlite_%'").fetchone()[0]
    rev = None
    if "alembic_version" in counts:
        row = dst_conn.execute("select version_num from alembic_version limit 1").fetchone()
        rev = row[0] if row else None
    dst_conn.close()
    return {
        "sqlite_path": dst.name,
        "integrity": integrity,
        "foreign_key_violations": fk,
        "counts": counts,
        "index_count": indexes,
        "alembic_revision": rev,
        "redacted_tables": cleared,
    }


def copy_tree(src: Path, dst: Path, exclude_names: set[str]) -> list[dict]:
    files = []
    if not src.exists():
        return files
    for p in sorted(src.rglob("*")):
        if not p.is_file():
            continue
        rel = p.relative_to(src)
        if any(part in exclude_names or part.endswith((".tmp", ".lock", "-wal", "-shm", ".pyc")) for part in rel.parts):
            continue
        target = dst / rel
        target.parent.mkdir(parents=True, exist_ok=True)
        if p.suffix.lower() in {".sqlite", ".db"}:
            # 使用 SQLite 在线备份 API，避免复制到写入中的半页。
            try:
                c = sqlite3.connect(f"file:{p}?mode=ro", uri=True, timeout=30)
                d = sqlite3.connect(target)
                try:
                    c.backup(d)
                finally:
                    c.close()
                    d.close()
            except sqlite3.DatabaseError:
                shutil.copy2(p, target)
        else:
            shutil.copy2(p, target)
        files.append({"rel": str(rel).replace("\\", "/"), "size": target.stat().st_size, "sha256": sha256_file(target)})
    return files


def cmd_backup(args) -> int:
    src_db = Path(args.db).resolve()
    if not src_db.is_file():
        print(f"ERROR: SQLite 文件不存在: {src_db}", file=sys.stderr)
        return 2
    out = Path(args.out).resolve()
    if out.exists() and any(out.iterdir()):
        print(f"ERROR: 备份目录必须为空或不存在: {out}", file=sys.stderr)
        return 2
    out.mkdir(parents=True, exist_ok=True)
    db_meta = sqlite_snapshot(src_db, out / "db" / "wordflow.db", redact=not args.include_sessions)
    file_groups = {}
    for raw in args.data_dir or []:
        d = Path(raw).resolve()
        if not d.is_dir():
            print(f"ERROR: 数据目录不存在: {d}", file=sys.stderr)
            return 2
        name = d.name
        dest = out / "data" / name
        dest.mkdir(parents=True, exist_ok=True)
        file_groups[name] = copy_tree(d, dest, {".env", "*.log"})
    manifest = {
        "format": "wordflow-p15-local-backup-v1",
        "created_at": datetime.now(timezone.utc).isoformat(),
        "source_db": src_db.name,
        "encrypted": False,
        "sessions_included": bool(args.include_sessions),
        "db": {**db_meta, "sha256": sha256_file(out / "db" / "wordflow.db")},
        "file_groups": file_groups,
        "file_count": sum(len(v) for v in file_groups.values()),
        "total_bytes": (out / "db" / "wordflow.db").stat().st_size + sum(f["size"] for v in file_groups.values() for f in v),
    }
    (out / "manifest.json").write_text(json.dumps(manifest, ensure_ascii=False, indent=2), encoding="utf-8")
    print(json.dumps({"ok": True, "out": str(out), "db_counts": db_meta["counts"], "file_count": manifest["file_count"], "total_bytes": manifest["total_bytes"]}, ensure_ascii=False))
    return 0


def verify_target(target: Path) -> tuple[bool, list[str]]:
    errors: list[str] = []
    manifest_path = target / "manifest.json"
    if not manifest_path.is_file():
        return False, ["manifest.json 缺失"]
    manifest = json.loads(manifest_path.read_text(encoding="utf-8"))
    db_path = target / "db" / "wordflow.db"
    if not db_path.is_file():
        errors.append("db/wordflow.db 缺失")
    else:
        if sha256_file(db_path) != manifest["db"]["sha256"]:
            errors.append("DB SHA256 与 manifest 不一致")
        conn = sqlite3.connect(f"file:{db_path}?mode=ro", uri=True)
        try:
            integrity = conn.execute("pragma integrity_check").fetchone()[0]
            if integrity != "ok":
                errors.append(f"integrity_check={integrity}")
            fk = conn.execute("pragma foreign_key_check").fetchall()
            if fk:
                errors.append(f"foreign_key_check 失败: {len(fk)} 行")
            for table, expected in manifest["db"]["counts"].items():
                actual = conn.execute(f'select count(*) from "{table}"').fetchone()[0]
                if actual != expected:
                    errors.append(f"表 {table} 行数不一致: {actual} != {expected}")
        finally:
            conn.close()
    for group, files in manifest.get("file_groups", {}).items():
        for item in files:
            p = target / "data" / group / item["rel"]
            if not p.is_file():
                errors.append(f"数据文件缺失: {group}/{item['rel']}")
            elif sha256_file(p) != item["sha256"]:
                errors.append(f"数据文件 SHA256 不一致: {group}/{item['rel']}")
    return not errors, errors


def cmd_restore(args) -> int:
    backup = Path(args.backup).resolve()
    target = Path(args.target).resolve()
    if not (backup / "manifest.json").is_file():
        print("ERROR: 备份缺少 manifest.json", file=sys.stderr)
        return 2
    if target.exists() and any(target.iterdir()):
        print(f"ERROR: 恢复目标目录必须为空或不存在，避免覆盖现有数据: {target}", file=sys.stderr)
        return 2
    target.mkdir(parents=True, exist_ok=True)
    shutil.copy2(backup / "manifest.json", target / "manifest.json")
    (target / "db").mkdir(exist_ok=True)
    shutil.copy2(backup / "db" / "wordflow.db", target / "db" / "wordflow.db")
    manifest = json.loads((backup / "manifest.json").read_text(encoding="utf-8"))
    for group in manifest.get("file_groups", {}):
        shutil.copytree(backup / "data" / group, target / "data" / group, dirs_exist_ok=True)
    ok, errors = verify_target(target)
    print(json.dumps({"ok": ok, "target": str(target), "errors": errors}, ensure_ascii=False))
    return 0 if ok else 1


def cmd_verify(args) -> int:
    ok, errors = verify_target(Path(args.target).resolve())
    print(json.dumps({"ok": ok, "errors": errors}, ensure_ascii=False))
    return 0 if ok else 1


def cmd_inspect(args) -> int:
    p = Path(args.db).resolve()
    conn = sqlite3.connect(f"file:{p}?mode=ro", uri=True)
    try:
        print(json.dumps({
            "integrity": conn.execute("pragma integrity_check").fetchone()[0],
            "fk_violations": len(conn.execute("pragma foreign_key_check").fetchall()),
            "counts": {t: conn.execute(f'select count(*) from "{t}"').fetchone()[0] for t in sqlite_tables(conn)},
        }, ensure_ascii=False))
    finally:
        conn.close()
    return 0


def main() -> int:
    p = argparse.ArgumentParser()
    sub = p.add_subparsers(dest="cmd", required=True)
    b = sub.add_parser("backup")
    b.add_argument("--db", required=True)
    b.add_argument("--data-dir", action="append", default=[])
    b.add_argument("--out", required=True)
    b.add_argument("--include-sessions", action="store_true", help="包含会话/设备/日志表（仅隔离测试，不建议生产）")
    b.set_defaults(func=cmd_backup)
    r = sub.add_parser("restore")
    r.add_argument("--backup", required=True)
    r.add_argument("--target", required=True)
    r.set_defaults(func=cmd_restore)
    v = sub.add_parser("verify")
    v.add_argument("--target", required=True)
    v.set_defaults(func=cmd_verify)
    i = sub.add_parser("inspect")
    i.add_argument("--db", required=True)
    i.set_defaults(func=cmd_inspect)
    args = p.parse_args()
    return args.func(args)


if __name__ == "__main__":
    raise SystemExit(main())