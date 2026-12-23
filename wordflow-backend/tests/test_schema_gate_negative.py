"""Negative startup-gate cases (D-06): a drifted cloud schema must stop the app.

The gate is exercised with an injected fingerprint instead of touching the real
database, so a missing/extra column or an unknown business table each have to
produce a readable refusal.
"""
from __future__ import annotations

import pytest

from app.database import schema_gate


@pytest.fixture
def patched(monkeypatch):
    expected = schema_gate.expected_fingerprint()
    assert expected, "模型元数据为空，无法构造指纹"
    actual = {table: dict(columns) for table, columns in expected.items()}

    monkeypatch.setattr(schema_gate, "current_revision", lambda engine: schema_gate.head_revision())
    monkeypatch.setattr(schema_gate, "actual_fingerprint", lambda engine: actual)
    return expected, actual


def _victim(expected):
    table = sorted(expected)[0]
    return table, sorted(expected[table])[0]


def test_gate_passes_on_matching_schema(patched):
    # Baseline: identical fingerprints must not raise (guards the negative cases).
    schema_gate.run_startup_gate(object(), allow_upgrade=False)


def test_gate_rejects_missing_column(patched):
    expected, actual = patched
    table, column = _victim(expected)
    del actual[table][column]

    with pytest.raises(RuntimeError) as exc:
        schema_gate.run_startup_gate(object(), allow_upgrade=False)
    message = str(exc.value)
    assert "结构与当前模型不一致" in message
    assert f"{table}.{column} 缺失" in message


def test_gate_rejects_extra_column(patched):
    expected, actual = patched
    table, column = _victim(expected)
    actual[table]["qa_unexpected"] = "integer"

    with pytest.raises(RuntimeError) as exc:
        schema_gate.run_startup_gate(object(), allow_upgrade=False)
    assert f"{table}.qa_unexpected 存在多余列" in str(exc.value)


def test_gate_rejects_type_drift(patched):
    expected, actual = patched
    table, column = _victim(expected)
    actual[table][column] = "text"

    with pytest.raises(RuntimeError) as exc:
        schema_gate.run_startup_gate(object(), allow_upgrade=False)
    assert f"{table}.{column} 类型不一致" in str(exc.value)


def test_gate_rejects_unknown_business_table(patched):
    expected, actual = patched
    actual["qa_stray_table"] = {"id": "integer"}

    with pytest.raises(RuntimeError) as exc:
        schema_gate.run_startup_gate(object(), allow_upgrade=False)
    assert "存在未知业务表 qa_stray_table" in str(exc.value)


def test_gate_rejects_stale_revision(monkeypatch):
    monkeypatch.setattr(schema_gate, "current_revision", lambda engine: "0004")
    monkeypatch.setattr(schema_gate, "head_revision", lambda: "0009")

    with pytest.raises(RuntimeError) as exc:
        schema_gate.run_startup_gate(object(), allow_upgrade=False)
    assert "0004" in str(exc.value) and "0009" in str(exc.value)


def test_platform_tables_are_ignored(monkeypatch):
    expected = schema_gate.expected_fingerprint()
    for name in schema_gate.PLATFORM_TABLES:
        assert name not in expected
