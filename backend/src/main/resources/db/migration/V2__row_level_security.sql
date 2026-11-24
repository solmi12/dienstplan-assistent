-- V2: row-level security (RLS). PostgreSQL itself only shows rows of the current home.
--
-- * Migrations run as the table owner (DB_USER). The owner and superusers bypass RLS.
-- * The application connects as the app user (DB_APP_USER): no owner, no superuser, no BYPASSRLS,
--   only SELECT/INSERT/UPDATE/DELETE. For this user every table is filtered by the home
--   set for the current transaction:  SELECT set_config('app.home_id', '<uuid>', true)
-- * Fail closed: if no home is set, current_home_id() is NULL and every query returns nothing.
--
-- Flyway placeholders (app_db_user, app_db_password) come from spring.flyway.placeholders,
-- so the password never lives in git. Note: Flyway replaces placeholders even inside comments.
-- The password must not contain a single quote.

DO $$
BEGIN
    IF NOT EXISTS (SELECT FROM pg_roles WHERE rolname = '${app_db_user}') THEN
        CREATE ROLE ${app_db_user} LOGIN PASSWORD '${app_db_password}'
            NOSUPERUSER NOBYPASSRLS NOCREATEDB NOCREATEROLE;
    END IF;
END
$$;

-- The home of the current transaction, or NULL. nullif: after a transaction ends, the setting is ''.
CREATE FUNCTION current_home_id() RETURNS uuid
    LANGUAGE sql STABLE
AS $$ SELECT nullif(current_setting('app.home_id', true), '')::uuid $$;

-- Data access only: no DDL, no access to Flyway's own table.
GRANT USAGE ON SCHEMA public TO ${app_db_user};
GRANT SELECT, INSERT, UPDATE, DELETE ON ALL TABLES IN SCHEMA public TO ${app_db_user};
REVOKE ALL ON ${flyway:table} FROM ${app_db_user};
-- Audit log is append only.
REVOKE UPDATE, DELETE ON audit_log FROM ${app_db_user};
-- Tables created by later migrations get the same data rights (RLS must still be enabled per table).
ALTER DEFAULT PRIVILEGES IN SCHEMA public GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO ${app_db_user};

-- home: a user sees only their own home.
ALTER TABLE home ENABLE ROW LEVEL SECURITY;
CREATE POLICY home_isolation ON home
    USING (id = current_home_id()) WITH CHECK (id = current_home_id());

-- Every other table: rows of the current home only, for reading and for writing.
ALTER TABLE app_user ENABLE ROW LEVEL SECURITY;
CREATE POLICY home_isolation ON app_user
    USING (home_id = current_home_id()) WITH CHECK (home_id = current_home_id());

ALTER TABLE building ENABLE ROW LEVEL SECURITY;
CREATE POLICY home_isolation ON building
    USING (home_id = current_home_id()) WITH CHECK (home_id = current_home_id());

ALTER TABLE employee ENABLE ROW LEVEL SECURITY;
CREATE POLICY home_isolation ON employee
    USING (home_id = current_home_id()) WITH CHECK (home_id = current_home_id());

ALTER TABLE employee_building ENABLE ROW LEVEL SECURITY;
CREATE POLICY home_isolation ON employee_building
    USING (home_id = current_home_id()) WITH CHECK (home_id = current_home_id());

ALTER TABLE contract ENABLE ROW LEVEL SECURITY;
CREATE POLICY home_isolation ON contract
    USING (home_id = current_home_id()) WITH CHECK (home_id = current_home_id());

ALTER TABLE preference ENABLE ROW LEVEL SECURITY;
CREATE POLICY home_isolation ON preference
    USING (home_id = current_home_id()) WITH CHECK (home_id = current_home_id());

ALTER TABLE shift_code ENABLE ROW LEVEL SECURITY;
CREATE POLICY home_isolation ON shift_code
    USING (home_id = current_home_id()) WITH CHECK (home_id = current_home_id());

ALTER TABLE requirement ENABLE ROW LEVEL SECURITY;
CREATE POLICY home_isolation ON requirement
    USING (home_id = current_home_id()) WITH CHECK (home_id = current_home_id());

ALTER TABLE rule ENABLE ROW LEVEL SECURITY;
CREATE POLICY home_isolation ON rule
    USING (home_id = current_home_id()) WITH CHECK (home_id = current_home_id());

ALTER TABLE schedule ENABLE ROW LEVEL SECURITY;
CREATE POLICY home_isolation ON schedule
    USING (home_id = current_home_id()) WITH CHECK (home_id = current_home_id());

ALTER TABLE assignment ENABLE ROW LEVEL SECURITY;
CREATE POLICY home_isolation ON assignment
    USING (home_id = current_home_id()) WITH CHECK (home_id = current_home_id());

ALTER TABLE month_balance ENABLE ROW LEVEL SECURITY;
CREATE POLICY home_isolation ON month_balance
    USING (home_id = current_home_id()) WITH CHECK (home_id = current_home_id());

ALTER TABLE audit_log ENABLE ROW LEVEL SECURITY;
CREATE POLICY home_isolation ON audit_log
    USING (home_id = current_home_id()) WITH CHECK (home_id = current_home_id());
