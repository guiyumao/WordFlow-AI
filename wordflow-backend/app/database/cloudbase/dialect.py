"""SQLAlchemy dialect for CloudBase PostgreSQL HTTP gateway.

The dialect advertises ``name='postgresql'`` so existing PostgreSQL-specific
code paths (on-conflict inserts, FOR UPDATE, Alembic branches) stay active.
"""

from __future__ import annotations

import json
from datetime import date, datetime, timezone

from sqlalchemy import types as sqltypes
from sqlalchemy.dialects import postgresql
from sqlalchemy.dialects.postgresql.base import PGDialect

from . import dbapi


class CloudBaseDateTime(sqltypes.DateTime):
    def result_processor(self, dialect, coltype):
        def process(value):
            if value is None or isinstance(value, datetime):
                return value
            try:
                parsed = datetime.fromisoformat(str(value).strip().replace("Z", "+00:00"))
            except ValueError:
                return value
            if not self.timezone:
                return parsed.replace(tzinfo=None)
            return parsed.astimezone(timezone.utc) if parsed.tzinfo else parsed.replace(tzinfo=timezone.utc)
        return process


class CloudBaseDate(sqltypes.Date):
    def result_processor(self, dialect, coltype):
        def process(value):
            if value is None or isinstance(value, date):
                return value
            try:
                return date.fromisoformat(str(value).strip()[:10])
            except ValueError:
                return value
        return process


class CloudBaseBoolean(sqltypes.Boolean):
    def result_processor(self, dialect, coltype):
        def process(value):
            if value is None or isinstance(value, bool):
                return value
            return str(value).strip().lower() in {"true", "t", "1", "yes", "y", "on"}
        return process


class CloudBaseInteger(sqltypes.Integer):
    def result_processor(self, dialect, coltype):
        def process(value):
            if value is None or isinstance(value, int):
                return value
            return int(str(value).strip())
        return process


class CloudBaseBigInteger(sqltypes.BigInteger):
    def result_processor(self, dialect, coltype):
        def process(value):
            if value is None or isinstance(value, int):
                return value
            return int(str(value).strip())
        return process


class CloudBaseFloat(sqltypes.Float):
    def result_processor(self, dialect, coltype):
        def process(value):
            if value is None or isinstance(value, float):
                return value
            return float(str(value).strip())
        return process


class CloudBaseJSON(sqltypes.JSON):
    """JSON columns arrive already decoded: the gateway returns them as JSON values."""

    def result_processor(self, dialect, coltype):
        def process(value):
            if value is None or isinstance(value, (dict, list, int, float, bool)):
                return value
            if isinstance(value, (bytes, bytearray)):
                value = value.decode("utf-8")
            if isinstance(value, str):
                try:
                    return json.loads(value)
                except ValueError:
                    return value
            return value
        return process


class CloudBaseDialect(PGDialect):
    name = "postgresql"
    driver = "cloudbase"
    supports_statement_cache = True
    supports_native_json_deserialization = False
    render_bind_cast = True
    _json_deserializer = staticmethod(
        lambda value: json.loads(value) if isinstance(value, (str, bytes, bytearray)) else value
    )

    colspecs = dict(PGDialect.colspecs)
    colspecs[sqltypes.DateTime] = CloudBaseDateTime
    colspecs[sqltypes.Date] = CloudBaseDate
    colspecs[sqltypes.Boolean] = CloudBaseBoolean
    colspecs[sqltypes.Integer] = CloudBaseInteger
    colspecs[sqltypes.BigInteger] = CloudBaseBigInteger
    colspecs[sqltypes.Float] = CloudBaseFloat
    colspecs[sqltypes.JSON] = CloudBaseJSON
    colspecs[postgresql.JSON] = CloudBaseJSON
    colspecs[postgresql.JSONB] = CloudBaseJSON

    @classmethod
    def import_dbapi(cls):
        return dbapi

    def create_connect_args(self, url):
        from app.core.config import settings

        env_id = url.host or ""
        if not env_id:
            env_id = settings.cloudbase_env_id or ""
        return [], {
            "env_id": env_id,
            "api_key": settings.cloudbase_api_key,
            "gateway_url": settings.cloudbase_gateway_url,
            "timeout": settings.cloudbase_timeout_sec,
            "read_retries": settings.cloudbase_read_retries,
        }

    def on_connect(self):
        return None
