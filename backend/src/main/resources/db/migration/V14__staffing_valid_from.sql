-- Staffing gets a validity (user decision 2026-11-27): old plans are always checked with the numbers
-- valid then, never changed. The PDL saves the whole list from a date on; the list before it ends the
-- day before (valid_to). An empty list from a date = no staffing from then on (only valid_to marks it).
--
-- Existing rows are valid from 2000-01-01: until now every plan (old ones too) was checked with them,
-- so this keeps today's behaviour. 2000-01-01 is the "since always" date used for the dev legend too.

ALTER TABLE requirement
    ADD COLUMN valid_from date,
    ADD COLUMN valid_to   date;

UPDATE requirement SET valid_from = DATE '2000-01-01';

ALTER TABLE requirement
    ALTER COLUMN valid_from SET NOT NULL,
    ADD CONSTRAINT requirement_valid_range CHECK (valid_to IS NULL OR valid_to >= valid_from),
    DROP CONSTRAINT requirement_one_per_shift,
    ADD CONSTRAINT requirement_one_per_shift UNIQUE NULLS NOT DISTINCT (home_id, building_id, category, valid_from);
