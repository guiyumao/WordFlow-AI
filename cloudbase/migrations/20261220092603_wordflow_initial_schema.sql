-- WordFlow full schema from Alembic 0001-0009 (offline SQL, BEGIN/COMMIT and RETURNING stripped)
-- Generated for CloudBase SHARED PG gateway; alembic_version ends at 0009.
CREATE TABLE alembic_version (
    version_num VARCHAR(32) NOT NULL,
    CONSTRAINT alembic_version_pkc PRIMARY KEY (version_num)
);
INSERT INTO alembic_version (version_num) VALUES ('0001');
