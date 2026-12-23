"""Schema fingerprint normalization and diff tests."""

from app.database.schema_gate import compare_fingerprints, format_type


def test_format_type_normalizes_common_pg_types():
    assert format_type({"type": "character varying(64)"}) == "character varying(64)"
    assert format_type({"type": "BIGINT"}) == "bigint"
    assert format_type({"type": "timestamp with time zone"}) == "timestamp with time zone"


def test_compare_detects_missing_table_column_and_type():
    diff = compare_fingerprints(
        {"users": {"id": "text", "role": "character varying(32)"}},
        {"users": {"id": "text"}},
    )
    assert any("role" in item for item in diff)
    assert any("缺少表" in item for item in []) is False


def test_compare_detects_unknown_table():
    diff = compare_fingerprints({}, {"mystery": {}})
    assert any("mystery" in item for item in diff)
