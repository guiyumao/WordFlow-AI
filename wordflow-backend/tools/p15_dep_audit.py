"""P15 依赖与许可证盘点（离线可复跑）。漏洞审计需联网/专用扫描器，缺失时如实标记 NOT TESTED。"""
from __future__ import annotations

import importlib.metadata
import json
import os
import platform
import re
import sys
from datetime import datetime, timezone
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
BACKEND = ROOT / "wordflow-backend"
WEB = ROOT / "web"
OUT = ROOT / "docs" / "development" / "P15" / "dependency-audit.json"


def python_packages():
    out = []
    for dist in sorted(importlib.metadata.distributions(), key=lambda d: (d.metadata.get("Name") or "").lower()):
        name = dist.metadata.get("Name") or ""
        lic = dist.metadata.get("License") or ""
        if not lic or len(lic) > 120:
            lic = dist.metadata.get("License-Expression") or "UNKNOWN"
            if len(lic) > 120:
                lic = "SEE-METADATA"
        out.append({"name": name, "version": dist.version, "license": lic.strip()})
    return out


def node_packages():
    root = WEB / "node_modules"
    out = []
    if not root.exists():
        return out
    candidates = []
    for d in root.iterdir():
        if d.name.startswith("."):
            continue
        if d.name.startswith("@") and d.is_dir():
            candidates.extend([p for p in d.iterdir() if p.is_dir()])
        elif d.is_dir():
            candidates.append(d)
    for p in sorted(candidates, key=lambda x: x.name):
        pj = p / "package.json"
        if not pj.is_file():
            continue
        try:
            meta = json.loads(pj.read_text(encoding="utf-8"))
        except Exception:
            continue
        lic = meta.get("license")
        if isinstance(lic, dict):
            lic = lic.get("type") or "SEE-LICENSE"
        out.append({"name": meta.get("name", p.name), "version": meta.get("version", ""), "license": lic or "UNKNOWN"})
    return out


def main() -> int:
    req = (BACKEND / "requirements.txt").read_text(encoding="utf-8")
    req_lines = [l.strip() for l in req.splitlines() if l.strip() and not l.startswith("#")]
    unpinned = [l for l in req_lines if "==" not in l]
    py = python_packages()
    node = node_packages()
    reg = os.environ.get("PIP_INDEX_URL", "") or ""
    data = {
        "generated_at": datetime.now(timezone.utc).isoformat(),
        "environment": {"python": platform.python_version(), "os": platform.platform()},
        "python": {
            "requirements_txt": req_lines,
            "unpinned_requirement_count": len(unpinned),
            "unpinned_requirements": unpinned,
            "installed_count": len(py),
            "installed": py,
            "pip_audit_available": False,
            "vulnerability_scan": "NOT_TESTED: 未安装 pip-audit，未进行 CVE 数据库匹配",
        },
        "web": {
            "package_lock_present": (WEB / "package-lock.json").is_file(),
            "installed_count": len(node),
            "installed": node,
            "npm_audit": "NOT_TESTED: 当前 npm 镜像 registry.npmmirror.com 未实现 audit 端点（404），未完成漏洞数据库扫描",
        },
        "android": {
            "note": "见 docs/development/P15/android-gradle-dependencies.log；AndroidX/AGP 版本由 Gradle 缓存离线解析，未调用在线漏洞库",
            "vulnerability_scan": "NOT_TESTED",
        },
        "license_findings": [],
        "summary": {},
    }
    # 找出许可证缺失/异常包与 copyleft 包供人工复核
    for eco, pkgs in (("python", py), ("web", node)):
        for p in pkgs:
            lic = (p.get("license") or "").upper()
            if lic in ("", "UNKNOWN", "NONE", "SEE-METADATA"):
                data["license_findings"].append({"ecosystem": eco, "name": p["name"], "version": p["version"], "issue": "license_unknown"})
            elif any(k in lic for k in ("GPL", "AGPL", "LGPL", "MPL", "SSPL")):
                data["license_findings"].append({"ecosystem": eco, "name": p["name"], "version": p["version"], "issue": f"review_copyleft:{p['license']}"})
    data["summary"] = {
        "python_installed": len(py), "web_installed": len(node),
        "license_findings": len(data["license_findings"]),
        "python_unpinned": len(unpinned), "vulnerability_scan": "NOT_TESTED",
    }
    OUT.write_text(json.dumps(data, ensure_ascii=False, indent=2), encoding="utf-8")
    # 输出简洁摘要
    print(json.dumps({k: data[k] for k in ("summary", "license_findings")}, ensure_ascii=False, indent=2)[:4000])
    return 0


if __name__ == "__main__":
    raise SystemExit(main())