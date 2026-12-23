"""DBAPI-compatible driver that executes one SQL statement per CloudBase gateway call.

CloudBase SHARED PostgreSQL instances do not expose TCP. The gateway endpoint
``/v1/rdb/exec-pgsql`` accepts exactly one statement and returns a JSON array of
row objects. Every statement is therefore an implicit transaction; ``commit`` and
``rollback`` are intentionally no-ops (see docs/cloudbase-split/02_ARCH.md §2.4).

Security: the API key is only read from the environment / .env and is never
logged, never embedded in SQL, and never returned in exceptions.
"""

from __future__ import annotations

import json
import logging
import re
import time
import uuid
from datetime import date, datetime
from typing import Any, Callable, Iterable, Sequence

import httpx

logger = logging.getLogger("wordflow.cloudbase.dbapi")

apilevel = "2.0"
threadsafety = 2
paramstyle = "pyformat"

# The only role allowed on /v1/rdb/exec-pgsql. Without it the gateway silently falls
# back to a per-project read-only user, and every write fails with 25006 / 42501.
_ADMIN_ROLE = "cloudbase_postgres"


class Error(Exception):
    pass


class InterfaceError(Error):
    pass


class DatabaseError(Error):
    pass


class DataError(DatabaseError):
    pass


class OperationalError(DatabaseError):
    pass


class IntegrityError(DatabaseError):
    pass


class ProgrammingError(DatabaseError):
    pass


class NotSupportedError(DatabaseError):
    pass


class GatewayError(OperationalError):
    """Readable error carrying SQLSTATE metadata but never credentials."""

    def __init__(self, message: str, *, sqlstate: str = "", request_id: str = ""):
        self.sqlstate = sqlstate
        self.request_id = request_id
        super().__init__(message)


_BIND = re.compile(r"%\(([A-Za-z_][A-Za-z0-9_]*)\)s")
_WRITE = re.compile(r"^\s*(UPDATE|DELETE)\b", re.IGNORECASE)
_READ = re.compile(r"^\s*(SELECT|SHOW|EXPLAIN|WITH)\b", re.IGNORECASE)
_HAS_RETURNING = re.compile(r"\bRETURNING\b", re.IGNORECASE)
_SQLSTATE_MAP = {
    "23505": IntegrityError,
    "23503": IntegrityError,
    "23514": IntegrityError,
    "23502": IntegrityError,
    "23000": IntegrityError,
    "42P01": ProgrammingError,
    "42601": ProgrammingError,
    "42703": ProgrammingError,
    "42501": ProgrammingError,
    "42883": ProgrammingError,
    "40001": OperationalError,
    "40P01": OperationalError,
    "57014": OperationalError,
    "08000": OperationalError,
    "08003": OperationalError,
    "08006": OperationalError,
}


def _jsonable(value: Any) -> Any:
    if isinstance(value, (datetime, date)):
        return value.isoformat()
    if value is None or isinstance(value, (bool, int, float, str)):
        return value
    if isinstance(value, (dict, list, tuple)):
        return json.dumps(value, ensure_ascii=False, default=str)
    return str(value)


def rewrite_bindparams(operation: str, parameters: Any) -> tuple[str, list[Any]]:
    """Rewrite psycopg2 pyformat binds to PostgreSQL ``$n`` positional binds."""
    if isinstance(parameters, dict):
        args: list[Any] = []
        index: dict[str, int] = {}
        out: list[str] = []
        i = 0
        while i < len(operation):
            ch = operation[i]
            if ch == "%":
                if operation.startswith("%%", i):
                    out.append("%")
                    i += 2
                    continue
                match = _BIND.match(operation, i)
                if not match:
                    raise ProgrammingError("Unsupported bind placeholder in CloudBase SQL")
                name = match.group(1)
                if name not in parameters:
                    raise ProgrammingError(f"Missing bind parameter: {name}")
                if name not in index:
                    args.append(_jsonable(parameters[name]))
                    index[name] = len(args)
                out.append(f"${index[name]}")
                i = match.end()
                continue
            out.append(ch)
            i += 1
        return "".join(out), args
    if parameters is None:
        return operation, []
    if isinstance(parameters, (list, tuple)):
        return operation, [_jsonable(v) for v in parameters]
    return operation, [_jsonable(parameters)]


def _error_from_response(payload: dict[str, Any], status: int) -> Error:
    code = str(payload.get("code") or "")
    message = str(payload.get("message") or "CloudBase gateway error")
    request_id = str(payload.get("requestId") or "")
    sqlstate = code.removeprefix("DATABASE_") if code.startswith("DATABASE_") else ""
    if status in (401, 403) or code in {"UNAUTHORIZED", "ACTION_FORBIDDEN", "PERMISSION_DENIED"}:
        return GatewayError("CloudBase 网关鉴权失败，请检查服务端环境变量。", request_id=request_id)
    if sqlstate in _SQLSTATE_MAP:
        return _SQLSTATE_MAP[sqlstate](
            f"CloudBase PostgreSQL 错误 {sqlstate}: {message}",
        ) if sqlstate not in () else Error(message)
    if status >= 500:
        return GatewayError(f"CloudBase 网关服务错误: {message}", request_id=request_id)
    return ProgrammingError(f"CloudBase 网关请求失败: {message}")


def _raise_mapped(error: Error) -> None:
    """Attach SQLSTATE metadata to mapped errors without changing their class."""
    if isinstance(error, GatewayError):
        raise error
    setattr(error, "sqlstate", getattr(error, "sqlstate", ""))
    setattr(error, "request_id", getattr(error, "request_id", ""))
    raise error


def _make_error(sqlstate: str, message: str, request_id: str) -> Error:
    cls = _SQLSTATE_MAP.get(sqlstate, ProgrammingError)
    exc = cls(f"CloudBase PostgreSQL 错误 {sqlstate}: {message}")
    exc.sqlstate = sqlstate
    exc.request_id = request_id
    return exc


def _top_level_words(sql: str) -> list[tuple[str, int, int]]:
    """Uppercase words seen at parenthesis depth 0, with their offsets."""
    words: list[tuple[str, int, int]] = []
    depth = 0
    quote = ""
    index = 0
    length = len(sql)
    while index < length:
        char = sql[index]
        if quote:
            if char == quote:
                if index + 1 < length and sql[index + 1] == quote:
                    index += 2
                    continue
                quote = ""
            index += 1
            continue
        if char in ("'", '"'):
            quote = char
            index += 1
            continue
        if char == "(":
            depth += 1
            index += 1
            continue
        if char == ")":
            depth -= 1
            index += 1
            continue
        if char.isalpha() or char == "_":
            start = index
            while index < length and (sql[index].isalnum() or sql[index] == "_"):
                index += 1
            if depth == 0:
                words.append((sql[start:index].upper(), start, index))
            continue
        index += 1
    return words


def _split_top_level(text: str) -> list[str]:
    """Split a select list on commas that are not inside parentheses or quotes."""
    parts: list[str] = []
    buffer: list[str] = []
    depth = 0
    quote = ""
    index = 0
    length = len(text)
    while index < length:
        char = text[index]
        if quote:
            buffer.append(char)
            if char == quote:
                if index + 1 < length and text[index + 1] == quote:
                    buffer.append(text[index + 1])
                    index += 2
                    continue
                quote = ""
            index += 1
            continue
        if char in ("'", '"'):
            quote = char
            buffer.append(char)
            index += 1
            continue
        if char == "(":
            depth += 1
        elif char == ")":
            depth -= 1
        elif char == "," and depth == 0:
            parts.append("".join(buffer).strip())
            buffer = []
            index += 1
            continue
        buffer.append(char)
        index += 1
    if buffer:
        parts.append("".join(buffer).strip())
    return [part for part in parts if part]


def _item_name(item: str) -> str | None:
    """Best-effort output name of one select-list item; None when ambiguous."""
    words = _top_level_words(item)
    alias = ""
    for word, _start, end in reversed(words):
        if word == "AS":
            alias = item[end:].strip()
            break
    if alias:
        if alias.startswith('"') and alias.endswith('"'):
            return alias[1:-1]
        return alias if re.fullmatch(r"[A-Za-z_][\w$]*", alias) else None
    simple = item.strip()
    if simple.startswith('"'):
        if not simple.endswith('"'):
            return None
        return simple.strip('"').split('"."')[-1].strip('"')
    if re.fullmatch(r"[A-Za-z_][\w$]*(\.[A-Za-z_][\w$]*)?", simple):
        return simple.split(".")[-1]
    return None


def result_column_order(sql: str, *, placeholder: bool = False) -> list[str] | None:
    """Column order a PG result set would have, or None when it cannot be derived.

    The gateway serializes rows as JSON objects, and JSON object keys are sorted
    (the response comes back alphabetically). SQLAlchemy binds result processors by
    position, so rows must be re-ordered back to the statement's own column order.

    With ``placeholder=True`` items whose name cannot be resolved still occupy a
    slot (``_col<i>``) so that callers learn the correct column *count*. Only the
    count matters for a zero-row result: SQLAlchemy merges the description with the
    compiled statement positionally.
    """

    def _names(items: list[str]) -> list[str] | None:
        resolved = [_item_name(item) for item in items]
        if placeholder:
            return [name if name else f"_col{i}" for i, name in enumerate(resolved)]
        return None if any(name is None for name in resolved) else resolved  # type: ignore[return-value]

    words = _top_level_words(sql)
    if not words:
        return None
    returning = [word for word in words if word[0] == "RETURNING"]
    if returning:
        tail = sql[returning[-1][2]:]
        return _names(_split_top_level(tail))
    selects = [word for word in words if word[0] == "SELECT"]
    if not selects:
        return None
    select_end = selects[-1][2]
    following = [word for word in words if word[1] > select_end and word[0] in {"FROM", "UNION", "INTERSECT", "EXCEPT"}]
    list_end = following[0][1] if following else len(sql)
    body = sql[select_end:list_end]
    items = _split_top_level(body.lstrip(" DISTINCT"))
    if not items:
        return None
    return _names(items)


class Cursor:
    def __init__(self, connection: "Connection"):
        self.connection = connection
        self.description: Sequence[tuple] | None = None
        self.rowcount = -1
        self.arraysize = 1
        self._rows: list[tuple[Any, ...]] = []
        self._pos = 0
        self._last_sql = ""
        self._closed = False

    def _require_open(self) -> None:
        if self._closed:
            raise ProgrammingError("Cursor is closed")

    def execute(self, operation: str, parameters: Any = None) -> "Cursor":
        self._require_open()
        sql, args = rewrite_bindparams(operation, parameters)
        synthetic = False
        if _WRITE.match(sql) and not _HAS_RETURNING.search(sql):
            sql = sql.rstrip().rstrip(";") + " RETURNING 1 AS __wf_affected"
            synthetic = True

        rows = self.connection._execute(sql, args)
        self._last_sql = sql
        if synthetic:
            self.rowcount = len(rows)
            self.description = None
            self._rows = []
        elif rows:
            self.description = [(key, None, None, None, None, None, None) for key in rows[0]]
            self._rows = [tuple(row.values()) for row in rows]
            self.rowcount = len(rows)
            order = result_column_order(sql)
            keys = list(rows[0])
            if order and len(order) == len(keys) and set(order) == set(keys):
                self.description = [(name, None, None, None, None, None, None) for name in order]
                self._rows = [tuple(row.get(name) for name in order) for row in rows]
        elif _READ.match(sql):
            # A SELECT that matches no rows is still a result set, so DBAPI must
            # expose a description with the right column count. SQLAlchemy merges it
            # with the compiled statement positionally, so the names only have to be
            # unique placeholders where the SQL item cannot be named.
            names = result_column_order(sql, placeholder=True) or ["__empty__"]
            self.description = [(name, None, None, None, None, None, None) for name in names]
            self._rows = []
            self.rowcount = 0
        else:
            self.description = None
            self._rows = []
            self.rowcount = 0
        self._pos = 0
        return self

    def executemany(self, operation: str, seq_of_parameters: Iterable[Any]) -> "Cursor":
        for parameters in seq_of_parameters:
            self.execute(operation, parameters)
        return self

    def fetchone(self) -> tuple[Any, ...] | None:
        self._require_open()
        if self._pos >= len(self._rows):
            return None
        row = self._rows[self._pos]
        self._pos += 1
        return row

    def fetchmany(self, size: int | None = None) -> list[tuple[Any, ...]]:
        self._require_open()
        size = self.arraysize if size is None else size
        chunk = self._rows[self._pos:self._pos + size]
        self._pos += len(chunk)
        return chunk

    def fetchall(self) -> list[tuple[Any, ...]]:
        self._require_open()
        chunk = self._rows[self._pos:]
        self._pos = len(chunk)
        return chunk

    def close(self) -> None:
        self._closed = True
        self._rows = []

    def __iter__(self):
        while True:
            row = self.fetchone()
            if row is None:
                return
            yield row


class Connection:
    def __init__(
        self,
        env_id: str,
        api_key: str,
        gateway_url: str = "",
        timeout: float = 10.0,
        read_retries: int = 2,
        transport: Callable[[str, list[Any]], list[dict[str, Any]]] | None = None,
    ):
        if not env_id:
            raise InterfaceError("CloudBase 环境 ID 缺失")
        if not api_key:
            raise InterfaceError("CloudBase 模式需要 CLOUDBASE_API_KEY 环境变量")
        self.env_id = env_id
        self.api_key = api_key
        self.gateway_url = (gateway_url or f"https://{env_id}.api.tcloudbasegateway.com").rstrip("/")
        self.timeout = float(timeout)
        self.read_retries = max(0, int(read_retries))
        self.transport = transport
        self._client = None if transport else httpx.Client(
            timeout=httpx.Timeout(connect=3.0, read=self.timeout, write=self.timeout, pool=5.0),
            limits=httpx.Limits(max_connections=10, max_keepalive_connections=5),
        )
        self._closed = False

    def cursor(self) -> Cursor:
        if self._closed:
            raise InterfaceError("Connection is closed")
        return Cursor(self)

    def _execute(self, sql: str, args: list[Any]) -> list[dict[str, Any]]:
        if self._closed:
            raise InterfaceError("Connection is closed")
        assert self._client is not None or self.transport is not None
        request_id = str(uuid.uuid4())
        read_only = bool(_READ.match(sql))
        attempts = self.read_retries + 1 if read_only else 1
        last_exc: Error | None = None

        def call() -> list[dict[str, Any]]:
            if self.transport:
                return self.transport(sql, args)
            assert self._client is not None
            try:
                response = self._client.post(
                    f"{self.gateway_url}/v1/rdb/exec-pgsql",
                    # The gateway defaults to a per-project read-only role. Naming the
                    # application admin role is what makes DML/DDL possible at all.
                    json={"sql": sql, "parameters": args, "role": _ADMIN_ROLE},
                    headers={
                        "Authorization": f"Bearer {self.api_key}",
                        "Content-Type": "application/json",
                        "X-Request-Id": request_id,
                    },
                )
            except httpx.HTTPError as exc:
                raise GatewayError(f"CloudBase 网关连接失败: {type(exc).__name__}", request_id=request_id) from exc
            try:
                payload = response.json()
            except ValueError:
                payload = {}
            if response.status_code == 200 and isinstance(payload, list):
                return payload
            if response.status_code == 200:
                raise GatewayError("CloudBase 网关返回了非预期的数据格式", request_id=request_id)
            raise _error_from_response(payload if isinstance(payload, dict) else {}, response.status_code)

        for attempt in range(attempts):
            if attempt:
                time.sleep(0.1 * (3 ** (attempt - 1)))
            try:
                return call()
            except Error as exc:
                sqlstate = getattr(exc, "sqlstate", "")
                if read_only and (isinstance(exc, GatewayError) or sqlstate in {"40001", "40P01"}):
                    last_exc = exc
                    continue
                _raise_mapped(exc)
        assert last_exc is not None
        raise last_exc

    def commit(self) -> None:
        # Each statement is already committed by the gateway.
        return None

    def rollback(self) -> None:
        # No cross-statement transactions exist on this transport.
        return None

    def close(self) -> None:
        self._closed = True
        if self._client is not None:
            self._client.close()
            self._client = None

    def __enter__(self) -> "Connection":
        return self

    def __exit__(self, *_args) -> None:
        self.close()


def connect(*args, **kwargs) -> Connection:
    """DBAPI entry point. Accepts keyword args produced by the dialect."""
    if args and isinstance(args[0], dict):
        kwargs = {**args[0], **kwargs}
        args = ()
    if args:
        env_id = str(args[0])
        api_key = str(args[1]) if len(args) > 1 else kwargs.get("api_key", "")
        rest = dict(kwargs)
    else:
        env_id = str(kwargs.get("env_id", ""))
        api_key = str(kwargs.get("api_key", ""))
        rest = dict(kwargs)
    return Connection(env_id=env_id, api_key=api_key, **{
        k: v for k, v in rest.items() if k in {"gateway_url", "timeout", "read_retries", "transport"}
    })
