# Accounts and roles
Public registration always creates a student. Login, refresh and /api/v1/auth/me expose `data.user.role` and the backward-compatible `is_admin` Boolean. Roles come only from the server; do not add a client-side role selector that grants access.

- `student`: learning APIs, no administration.
- `content_editor` and `reviewer`: separate content duties where explicitly granted by a route.
- `admin`: existing administration endpoints and account role management. No account is an administrator by default.

After upgrading Alembic, register a real account normally, then on the backend host run once from the backend directory:
`python -m tools.bootstrap_first_admin --username EXACT_USERNAME --reason "Initial administrator approved"`.
It creates no account or password. It refuses while an active administrator exists. With an existing active administrator, use `PATCH /api/v1/admin/users/{id}/role` with `{"role":"reviewer","reason":"Approved review assignment"}`. This change and its actor/subject are written transactionally; do not put passwords or personal information in the reason. The new role is checked on the next API request, even in an already-open client.

Public signup refuses role/is_admin fields. Existing admins are preserved on upgrade and existing non-admins become students. Soft-deleted, disabled and revoked sessions cannot use protected APIs. Use `GET /api/v1/admin/users` for the existing account list; it now includes role. There are no demo admin credentials. Back up the database before any migration or downgrade: downgrading 0007 drops detailed roles and the role audit table (legacy admin flags are kept).
