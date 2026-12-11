-- V21: erasure request of a person who has left (GDPR Art. 17), user-facing name "Anonymisieren".
--
-- Coordinator choice 2026-12-11 (user may change): working-time records must be kept (ArbZG § 16: at least 2 years)
-- and old plans need the hours, so the person is not deleted but made anonymous: name "Anonym N", title gone; plan
-- entries, contracts and balances stay under that name. The app (EmployeeService.anonymize) also deletes the
-- person's wishes and personal rules and unlinks logins.
--
-- The audit log is append only for the app (V2). This function is the one narrow exception: it replaces the
-- person's name wherever it is a whole JSON string in the home's audit rows (e.g. "Anders, Anna" in an IMPORT
-- row), and drops the title in the rows about the person. It works only on the home of the transaction, only on a
-- person who has left (Aktiv bis before today) and is not anonymous yet, and renames the person in the same step.

ALTER TABLE employee ADD COLUMN anonymized_at timestamptz;

CREATE FUNCTION anonymize_employee(p_employee uuid, p_new_name text) RETURNS boolean
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path = public, pg_temp
AS $$
DECLARE
    v_home uuid := current_home_id();
    v_old  text;
BEGIN
    SELECT name INTO v_old FROM employee
    WHERE id = p_employee AND home_id = v_home AND anonymized_at IS NULL
      AND active_until IS NOT NULL AND active_until < CURRENT_DATE
    FOR UPDATE;
    IF v_old IS NULL THEN
        RETURN false;
    END IF;
    UPDATE audit_log
    SET before = replace(before::text, to_jsonb(v_old)::text, to_jsonb(p_new_name)::text)::jsonb,
        after  = replace(after::text,  to_jsonb(v_old)::text, to_jsonb(p_new_name)::text)::jsonb
    WHERE home_id = v_home
      AND (before::text LIKE '%' || to_jsonb(v_old)::text || '%' OR after::text LIKE '%' || to_jsonb(v_old)::text || '%');
    UPDATE audit_log
    SET before = CASE WHEN before ? 'title' THEN jsonb_set(before, '{title}', 'null') ELSE before END,
        after  = CASE WHEN after ? 'title' THEN jsonb_set(after, '{title}', 'null') ELSE after END
    WHERE home_id = v_home AND entity = 'employee' AND entity_id = p_employee;
    UPDATE employee SET name = p_new_name, title = NULL, anonymized_at = now() WHERE id = p_employee;
    RETURN true;
END
$$;

REVOKE ALL ON FUNCTION anonymize_employee(uuid, text) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION anonymize_employee(uuid, text) TO ${app_db_user};
