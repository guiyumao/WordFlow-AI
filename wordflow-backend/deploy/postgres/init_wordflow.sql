-- WordFlow AI V1.3 - PostgreSQL bootstrap (run once per cluster, as the admin role).
-- Passwords are NOT stored here. Execute with psql variables, e.g.:
--   psql -v dev_pw='...' -v test_pw='...' -v prod_pw='...' -v backup_pw='...' -f init_wordflow.sql
-- Every environment gets its own database and its own least-privilege login role.
-- Cross-database CONNECT is revoked from PUBLIC and granted only to the matching role.

\set ON_ERROR_STOP on

CREATE ROLE wordflow_dev_user LOGIN PASSWORD :'dev_pw';
CREATE ROLE wordflow_test_user LOGIN PASSWORD :'test_pw';
CREATE ROLE wordflow_prod_user LOGIN PASSWORD :'prod_pw';
CREATE ROLE wordflow_backup LOGIN PASSWORD :'backup_pw';

CREATE DATABASE wordflow_dev OWNER wordflow_admin;
CREATE DATABASE wordflow_test OWNER wordflow_admin;
CREATE DATABASE wordflow_prod OWNER wordflow_admin;

REVOKE ALL ON DATABASE wordflow_dev FROM PUBLIC;
REVOKE ALL ON DATABASE wordflow_test FROM PUBLIC;
REVOKE ALL ON DATABASE wordflow_prod FROM PUBLIC;

GRANT CONNECT, TEMPORARY ON DATABASE wordflow_dev TO wordflow_dev_user;
GRANT CONNECT, TEMPORARY ON DATABASE wordflow_test TO wordflow_test_user;
GRANT CONNECT, TEMPORARY ON DATABASE wordflow_prod TO wordflow_prod_user;

GRANT CONNECT ON DATABASE wordflow_dev TO wordflow_backup;
GRANT CONNECT ON DATABASE wordflow_test TO wordflow_backup;
GRANT CONNECT ON DATABASE wordflow_prod TO wordflow_backup;

-- Schema-level privileges inside each database.
\c wordflow_dev
GRANT USAGE, CREATE ON SCHEMA public TO wordflow_dev_user;
\c wordflow_test
GRANT USAGE, CREATE ON SCHEMA public TO wordflow_test_user;
\c wordflow_prod
GRANT USAGE, CREATE ON SCHEMA public TO wordflow_prod_user;
