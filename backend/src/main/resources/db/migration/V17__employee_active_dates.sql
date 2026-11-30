-- "Aktiv ab" / "Aktiv bis" per person (user decision 2026-11-30). "Active" is no longer a switch: it is worked
-- out from the dates (active on a day = active_from <= day and (active_until is null or active_until >= day)).
--
-- Existing people (backend choices, coordinator OK 2026-11-30):
--   active_from  = first contract start, else the day the person was created (audit CREATE), else 2000-01-01;
--                  moved back to the earliest saved entry, so no saved plan suddenly breaks the rule.
--   active_until = only for people who were inactive: the day before they were deactivated (last DEACTIVATE
--                  in the audit log), else yesterday, so they stay inactive today; moved forward to their last
--                  entry before today (deactivated mid-month, later shifts still in the plan), never to today
--                  or later, and never before active_from.

ALTER TABLE employee
    ADD COLUMN active_from  date,
    ADD COLUMN active_until date;

UPDATE employee e SET active_from = LEAST(
        COALESCE((SELECT min(c.valid_from) FROM contract c WHERE c.home_id = e.home_id AND c.employee_id = e.id),
                 (SELECT min(a.at)::date FROM audit_log a
                  WHERE a.home_id = e.home_id AND a.entity = 'employee' AND a.entity_id = e.id AND a.action = 'CREATE'),
                 DATE '2000-01-01'),
        COALESCE((SELECT min(s.date) FROM assignment s WHERE s.home_id = e.home_id AND s.employee_id = e.id),
                 DATE '9999-12-31'));

UPDATE employee e SET active_until = GREATEST(
        e.active_from,
        LEAST(COALESCE((SELECT max(a.at)::date - 1 FROM audit_log a
                        WHERE a.home_id = e.home_id AND a.entity = 'employee' AND a.entity_id = e.id
                          AND a.action = 'DEACTIVATE'),
                       current_date - 1),
              current_date - 1),
        COALESCE((SELECT max(s.date) FROM assignment s
                  WHERE s.home_id = e.home_id AND s.employee_id = e.id AND s.date < current_date),
                 DATE '2000-01-01'))
WHERE NOT e.active;

ALTER TABLE employee
    ALTER COLUMN active_from SET NOT NULL,
    ALTER COLUMN active_from SET DEFAULT DATE '2000-01-01',  -- only for rows written without the API (dev seeds); the API always sets it
    ADD CONSTRAINT employee_active_dates_check CHECK (active_until IS NULL OR active_until >= active_from),
    DROP COLUMN active;
