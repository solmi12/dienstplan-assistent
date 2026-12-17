-- DEV ONLY. Resets ONE home to empty, as if it had just been created (decision 2026-12-17, part 1).
-- The home is read from the setting dev.reset_home (set by reset-home.sh). Other homes are not touched.
-- Kept: the home itself, its logins (app_user, link to an employee removed) and the audit log.
-- Deleted: plans, employees and their data, stations, staffing, shift codes, rules, learned import layouts
-- and Soll formulas (a home without rule rows uses the legal defaults from code).
-- Runs as the database owner (bypasses row-level security), in one transaction: all or nothing.
-- A new table with home_id must be added here; ResetHomeScriptTest fails until it is.
BEGIN;

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM home WHERE id = current_setting('dev.reset_home')::uuid) THEN
        RAISE EXCEPTION 'No home with id %', current_setting('dev.reset_home');
    END IF;
END
$$;

DELETE FROM assignment      WHERE home_id = current_setting('dev.reset_home')::uuid;
DELETE FROM schedule        WHERE home_id = current_setting('dev.reset_home')::uuid;
DELETE FROM month_balance   WHERE home_id = current_setting('dev.reset_home')::uuid;
DELETE FROM template_rule   WHERE home_id = current_setting('dev.reset_home')::uuid;
DELETE FROM preference      WHERE home_id = current_setting('dev.reset_home')::uuid;
DELETE FROM contract        WHERE home_id = current_setting('dev.reset_home')::uuid;
DELETE FROM employee_building WHERE home_id = current_setting('dev.reset_home')::uuid;
UPDATE app_user SET employee_id = NULL WHERE home_id = current_setting('dev.reset_home')::uuid;
DELETE FROM employee        WHERE home_id = current_setting('dev.reset_home')::uuid;
DELETE FROM shift_code      WHERE home_id = current_setting('dev.reset_home')::uuid;
DELETE FROM requirement     WHERE home_id = current_setting('dev.reset_home')::uuid;
DELETE FROM building        WHERE home_id = current_setting('dev.reset_home')::uuid;
DELETE FROM rule            WHERE home_id = current_setting('dev.reset_home')::uuid;
DELETE FROM import_layout   WHERE home_id = current_setting('dev.reset_home')::uuid;
DELETE FROM soll_formula    WHERE home_id = current_setting('dev.reset_home')::uuid;

COMMIT;
