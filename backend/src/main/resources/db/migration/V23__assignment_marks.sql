-- V23: marks next to the day's entry (user OK 2026-12-11 for this structural change).
--
-- Until now a person had at most one entry per day, so a mark from the plan file that is a legend code (e.g. PA
-- "Praxisanleitung" or WF next to a shift) was read but not saved. Now a day has at most one main entry
-- (mark = false, as before) plus marks (mark = true): each code at most once per day. Existing rows are main entries.
-- Coordinator choices (user may change): a cell with only a mark becomes the day's main entry; clearing a day in the
-- plan removes its marks too; marks have no station.

ALTER TABLE assignment ADD COLUMN mark boolean NOT NULL DEFAULT false;

ALTER TABLE assignment DROP CONSTRAINT assignment_schedule_id_employee_id_date_key;
CREATE UNIQUE INDEX assignment_one_main_per_day ON assignment (schedule_id, employee_id, date) WHERE NOT mark;
CREATE UNIQUE INDEX assignment_mark_once_per_day ON assignment (schedule_id, employee_id, date, shift_code_id) WHERE mark;
