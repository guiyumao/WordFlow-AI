"""Single-valued, server-owned WordFlow account roles."""
from typing import Literal, get_args

AccountRole = Literal["student", "content_editor", "reviewer", "admin"]
ROLES = frozenset(get_args(AccountRole))
