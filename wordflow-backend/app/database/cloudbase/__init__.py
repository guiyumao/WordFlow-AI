"""CloudBase PostgreSQL gateway driver for SQLAlchemy.

The public URL form is ``postgresql+cloudbase://<envId>``. Importing this package
registers the dialect; no secret is ever part of the URL.
"""

from sqlalchemy.dialects import registry

registry.register(
    "postgresql.cloudbase",
    "app.database.cloudbase.dialect",
    "CloudBaseDialect",
)

__all__ = ["CloudBaseDialect"]
