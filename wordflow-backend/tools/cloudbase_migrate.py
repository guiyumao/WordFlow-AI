"""One entry point for CloudBase backup, preflight, apply, verify and rollback.

The default is dry-run: without ``--apply`` nothing is written to the cloud.
Every report is sanitized and no credential value is ever printed or stored.
"""

from __future__ import annotations

import argparse
import json
import logging
from datetime import datetime, timezone
from pathlib import Path
from typing import Any

from cloudbase_common import (
    BACKEND_ROOT,
    REPO_ROOT,
    MigrationError,
    count_rows,
    current_revision,
    diff_plan,
    estimate_ddl_statement_count,
    gateway_ping,
    head_revision,
    load_tables,
    make_source_engine,
    make_target_engine,
    public_object_names,
    safe_error,
    safe_rows,
    target_label,
    utc_stamp,
    write_report,
)

logger = logging.getLogger("wordflow.cloudbase.migrate")
BACKUP_ROOT = REPO_ROOT / "docs" / "cloudbase-split" / "backup"

SUBCOMMANDS = (
    ("backup", "只读拷贝 SQLite .db/-wal/-shm 三件套并校验副本"),
    ("preflight", "默认只读预检，生成计划报告"),
    ("apply", "需 --apply：schema → 安全加固 → 数据 → 序列 → verify → 报告"),
    ("verify", "独立只读校验，输出 JSON+MD，FAIL 时退出码非 0"),
    ("rollback", "--show 打印回退步骤；--drop-schema --confirm 才清理云端"),
)


def _add_shared_options(parser: argparse.ArgumentParser) -> None:
    parser.add_argument("--apply", action="store_true", help="显式允许写入云端（不带则为 dry-run）")
    parser.add_argument("--confirm", action="store_true", help="配合 --drop-schema 才生效")
    parser.add_argument("--sqlite-src", default="", help="SQLite 备份副本路径（绝不读取源库）")
    parser.add_argument("--replace-rows", action="store_true", help="冲突时 DO UPDATE 而非 DO NOTHING")
    parser.add_argument("--reset-schema", action="store_true", help="允许清除残留业务表后重放 Alembic")
    parser.add_argument("--dry-run", action="store_true", help="只生成计划，等同 preflight")
    parser.add_argument("--hardening-defaults", action="store_true", help="可选：修改 public schema 默认权限")


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(
        prog="cloudbase_migrate.py",
        description="WordFlow CloudBase 迁移工具（默认 dry-run，云端零写入）",
    )
    subparsers = parser.add_subparsers(dest="command", metavar="{backup,preflight,apply,verify,rollback}")
    for name, help_text in SUBCOMMANDS:
        sub = subparsers.add_parser(name, help=help_text, description=help_text)
        _add_shared_options(sub)
        if name == "rollback":
            sub.add_argument("--show", action="store_true", help="打印切回 SQLite 的步骤（默认行为）")
            sub.add_argument("--drop-schema", action="store_true", help="删除云端业务表（需 --confirm）")
    return parser


def resolve_backup(explicit: str = "") -> Path | None:
    """Prefer the newest backup directory; never fall back to the live .db."""
    if explicit:
        path = Path(explicit).resolve()
        if not path.is_file():
            raise MigrationError(f"SQLite 快照不存在: {path.name}")
        return path
    if not BACKUP_ROOT.is_dir():
        return None
    candidates = sorted(
        (directory for directory in BACKUP_ROOT.iterdir() if directory.is_dir()),
        reverse=True,
    )
    for directory in candidates:
        snapshot = directory / "wordflow_backend.db"
        if snapshot.is_file():
            return snapshot.resolve()
    return None


def preflight(args: argparse.Namespace, *, write: bool = True) -> dict[str, Any]:
    """Read-only checks; a missing cloud schema is reported, never fatal."""
    tables = load_tables()
    names = [table.name for table in tables]
    source_path = resolve_backup(args.sqlite_src)
    report: dict[str, Any] = {
        "title": "CloudBase 迁移预检",
        "generated_at": datetime.now(timezone.utc).isoformat(),
        "generated_at_stamp": utc_stamp(),
        "status": "PASS",
        "target": "",
        "source": source_path.name if source_path else "无备份快照",
        "alembic": "",
        "credential_status": "已设置" if _credential_present() else "未设置",
        "checks": {},
        "errors": [],
        "warnings": [],
        "notes": [],
    }
    engine = make_target_engine()
    try:
        report["target"] = target_label(engine)
        try:
            report["checks"]["gateway_select_1"] = gateway_ping(engine)
        except Exception as exc:
            report["checks"]["gateway_select_1"] = False
            report["notes"].append("网关 SELECT 1 不可用: " + type(exc).__name__)
        try:
            objects = public_object_names(engine)
        except Exception as exc:
            objects = {"tables": [], "sequences": []}
            report["notes"].append("public 对象清单不可读: " + type(exc).__name__)
        report["checks"]["public_objects"] = objects
        try:
            revision = current_revision(engine)
        except Exception as exc:
            revision = None
            report["notes"].append("alembic_version 不可读: " + type(exc).__name__)
        head = head_revision()
        report["alembic"] = f"实际={revision or '空'} head={head}"
        business_present = [name for name in names if name in objects["tables"]]
        report["checks"]["business_tables_present"] = len(business_present)
        report["checks"]["alembic_head"] = revision == head
        if revision is None and business_present:
            report["errors"].append("已存在业务表但无 alembic_version，需 --reset-schema")
        if not objects["tables"]:
            report["notes"].append("云端 public 尚无业务 schema，这是迁移前的预期状态")
    finally:
        engine.dispose()

    source_counts: dict[str, int] = {}
    if source_path is None:
        report["warnings"].append("未找到备份快照；请先运行 backup，preflight 跳过源行数统计")
    else:
        source_engine = make_source_engine(source_path)
        try:
            source_counts = count_rows(source_engine, names)
        finally:
            source_engine.dispose()
    report["checks"]["source_tables"] = len([count for count in source_counts.values() if count >= 0])
    report["checks"]["source_rows"] = sum(source_counts.values())
    report["checks"]["estimated_ddl_statements"] = estimate_ddl_statement_count()
    report["checks"]["pending_insert_rows"] = sum(source_counts.values())

    cloud_tables = set(report["checks"].get("public_objects", {}).get("tables", []))
    target_counts = source_counts if not cloud_tables else None
    report["checks"]["diff_plan"] = diff_plan(source_counts, target_counts)
    report["notes"].append("diff_plan 中 target=null 表示云端 schema 尚未建立，无法逐表比对")
    report["status"] = "BLOCKED" if report["errors"] or not report["checks"].get("gateway_select_1") else "PASS"
    if write:
        report["reports"] = write_report("preflight", report)
    return report


def _credential_present() -> bool:
    from app.core.config import settings

    return bool(settings.cloudbase_api_key.strip())


def apply_migration(args: argparse.Namespace) -> dict[str, Any]:
    """Execute the full chain. Called only with an explicit ``--apply``."""
    from cloudbase_data import migrate_data
    from cloudbase_schema import prepare_schema
    from cloudbase_verify import verify_target

    if not args.apply or args.dry_run:
        report = preflight(args)
        report["notes"].append("未提供 --apply，已按 dry-run 执行，云端零写入")
        return report

    source_path = resolve_backup(args.sqlite_src)
    if source_path is None:
        raise MigrationError("缺少源快照：请先运行 backup 子命令或指定 --sqlite-src；拒绝读取源库。")

    source_engine = make_source_engine(source_path)
    target_engine = make_target_engine()
    started = datetime.now(timezone.utc)
    report: dict[str, Any] = {
        "title": "CloudBase 全量迁移报告",
        "generated_at": started.isoformat(),
        "generated_at_stamp": started.strftime("%Y%m%dT%H%M%SZ%f"),
        "status": "RUNNING",
        "target": target_label(target_engine),
        "source": source_path.name,
        "alembic": "",
        "steps": [],
        "errors": [],
        "warnings": [],
        "notes": [
            "结构来源 = Alembic 0001-0009；cloudbase_migrations 账本保持不写。",
            "日志仅记录 SQL 前 120 字符、参数个数与 request_id，不记录参数值。",
        ],
    }
    try:
        report["steps"].append({"step": "schema", "result": prepare_schema(
            target_engine,
            apply=True,
            reset_schema=args.reset_schema,
            hardening_defaults=args.hardening_defaults,
        )})
        report["notes"].append("schema 步骤完成后已立即逐表 REVOKE + RLS + 序列 REVOKE")

        report["steps"].append({"step": "data", "result": migrate_data(
            source_engine,
            target_engine,
            apply=True,
            replace_rows=args.replace_rows,
        )})

        verification = verify_target(target_engine, source_engine=source_engine, source_label=source_path.name)
        report["alembic"] = verification["alembic"]
        report["verification"] = verification
        report["status"] = verification["status"]
        report["errors"] = verification["errors"]
        report["warnings"] = verification["warnings"]
        report["notes"].extend(verification["notes"])
        verification["reports"] = write_report("verify", verification)
    except Exception as exc:
        report["status"] = "FAIL"
        report["errors"].append(safe_error(exc))
        report["notes"].append(
            "失败后可直接重跑 apply --apply：DDL/DML 均为逐语句执行，DO NOTHING 保证幂等。"
        )
        raise MigrationError(report["errors"][-1]) from exc
    finally:
        if verification_saved(report):
            report["reports"] = write_report("migration", report)
        target_engine.dispose()
        source_engine.dispose()
    return report


def verification_saved(report: dict[str, Any]) -> bool:
    return report["status"] != "RUNNING"


def rollback(args: argparse.Namespace) -> dict[str, Any]:
    """Show cutover steps or (with explicit confirmation) drop cloud tables."""
    if not args.drop_schema:
        steps = [
            "① 停 8019 服务，确认没有进程继续写 SQLite。",
            "② 备份当前云端新增行（verify 报告中的行数差异）。",
            "③ wordflow-backend/.env 将 DATABASE_URL 改回 sqlite:///./wordflow_backend.db。",
            "④ 启动服务，访问 /health/ready 确认 data_backend == sqlite。",
            "⑤ 跑 A-03 关键链路验收；云端新增行不会回流到 SQLite（无双写）。",
        ]
        for step in steps:
            print(step)
        return {"status": "SHOW", "steps": steps}

    if not args.confirm:
        raise MigrationError("危险操作：必须同时指定 --drop-schema 与 --confirm")

    engine = make_target_engine()
    tables = load_tables()
    report: dict[str, Any] = {
        "title": "CloudBase Schema 清理报告",
        "generated_at": datetime.now(timezone.utc).isoformat(),
        "generated_at_stamp": utc_stamp(),
        "status": "PASS",
        "target": target_label(engine),
        "source": "不适用",
        "alembic": "",
        "dropped": [],
        "errors": [],
        "warnings": ["仅删除本项目 Alembic 管理的业务表；平台对象与 PostGIS 不受影响。"],
        "notes": [],
    }
    try:
        with engine.connect() as connection:
            from sqlalchemy import text

            existing = {row[0] for row in safe_rows(connection,
                "SELECT c.relname::text FROM pg_class c JOIN pg_namespace n ON n.oid=c.relnamespace "
                "WHERE n.nspname='public' AND c.relkind='r'"
            )}
            for table in reversed(tables):
                if table.name not in existing:
                    continue
                connection.execute(text(f'DROP TABLE IF EXISTS public."{table.name}" CASCADE'))
                report["dropped"].append(table.name)
            if "alembic_version" in existing:
                connection.execute(text("DROP TABLE IF EXISTS public.alembic_version CASCADE"))
                report["dropped"].append("alembic_version")
            connection.commit()
    finally:
        engine.dispose()
    report["reports"] = write_report("rollback", report)
    return report


def main(argv: list[str] | None = None) -> int:
    parser = build_parser()
    args = parser.parse_args(argv)
    command = args.command or "preflight"
    if command == "rollback":
        args.show = getattr(args, "show", False)
        args.drop_schema = getattr(args, "drop_schema", False)

    logging.basicConfig(level=logging.INFO, format="%(levelname)s %(name)s: %(message)s")
    logging.getLogger("httpx").setLevel(logging.WARNING)
    try:
        if command == "backup":
            from cloudbase_backup import backup_sqlite

            report = backup_sqlite(args.sqlite_src or None)
            report["reports"] = write_report("backup", report)
        elif command == "preflight":
            report = preflight(args)
        elif command == "apply":
            report = apply_migration(args)
        elif command == "verify":
            from cloudbase_verify import run_verify

            report = run_verify(make_target_engine(), sqlite_src=args.sqlite_src or None)
        elif command == "rollback":
            report = rollback(args)
        else:  # pragma: no cover - argparse restricts the choices
            parser.error(f"未知子命令 {command}")
            return 2
    except Exception as exc:
        message = safe_error(exc)
        logger.error("%s", message)
        print(json.dumps({"status": "FAIL", "error": message}, ensure_ascii=False))
        return 1

    if command == "verify":
        print(json.dumps({
            "status": report["status"],
            "errors": report["errors"][:10],
            "reports": report.get("reports", {}),
        }, ensure_ascii=False))
        return 0 if report["status"] == "PASS" else 1

    print(json.dumps({
        "command": command,
        "status": report["status"],
        "target": report["target"],
        "errors": report.get("errors", [])[:10],
        "reports": report.get("reports", {}),
    }, ensure_ascii=False))
    return 0 if report["status"] in ("PASS", "SHOW") else 1


if __name__ == "__main__":
    raise SystemExit(main())
