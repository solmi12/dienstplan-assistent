-- Staffing per station and shift (user decision 2026-11-26): the PDL sets, for each station and shift,
-- the minimum and the "better" (ideal) number of Fachkräfte and Helfer. Same numbers every day.
-- building_id NULL = all stations together (e.g. one night for both).
-- Existing lines are converted: min_helfer = min_total - min_fachkraft; lines of different weekdays
-- become one line per station and shift with the highest numbers.

ALTER TABLE requirement
    ADD COLUMN min_helfer      smallint,
    ADD COLUMN ideal_fachkraft smallint,
    ADD COLUMN ideal_helfer    smallint;

UPDATE requirement SET min_helfer = min_total - min_fachkraft;

UPDATE requirement r
SET min_fachkraft = g.fk, min_helfer = g.helfer
FROM (SELECT home_id, building_id, category, max(min_fachkraft) AS fk, max(min_helfer) AS helfer
      FROM requirement GROUP BY home_id, building_id, category) g
WHERE r.home_id = g.home_id AND r.building_id IS NOT DISTINCT FROM g.building_id AND r.category = g.category;

DELETE FROM requirement r USING requirement o
WHERE r.home_id = o.home_id AND r.building_id IS NOT DISTINCT FROM o.building_id
  AND r.category = o.category AND r.id > o.id;

-- Dropping the columns also drops the old unique key (with weekday) and the check min_fachkraft <= min_total.
ALTER TABLE requirement DROP COLUMN weekday, DROP COLUMN min_total;

ALTER TABLE requirement
    ALTER COLUMN min_helfer SET NOT NULL,
    ALTER COLUMN min_helfer SET DEFAULT 0,
    ADD CONSTRAINT requirement_min_helfer CHECK (min_helfer >= 0),
    ADD CONSTRAINT requirement_ideal_fachkraft CHECK (ideal_fachkraft IS NULL OR ideal_fachkraft >= min_fachkraft),
    ADD CONSTRAINT requirement_ideal_helfer CHECK (ideal_helfer IS NULL OR ideal_helfer >= min_helfer),
    ADD CONSTRAINT requirement_one_per_shift UNIQUE NULLS NOT DISTINCT (home_id, building_id, category);
