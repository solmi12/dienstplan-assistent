-- V4: shift codes as the real MediFox legend needs them (docs/shift-codes.csv).
--
-- * code: up to 20 characters (e.g. "Besprechung").
-- * Split shifts (GD 06:45-10:45 | 15:00-20:45): a second time range start_time_2 / end_time_2.
-- * active: "delete" means retire = hidden from selection, kept in old plans.
-- * Not set yet = "to be set by PDL":
--     allowed_qualifications NULL;
--     building: building_id NULL AND all_buildings = false
--     (all_buildings = true means every building, building_id = one building).
-- * break_min may be empty: the legend shows no pause for some codes (S13, S2, AD, QB, F1, GD, ...).
-- Hours stay numeric(4,2): every legend value has exactly two decimals and is stored as written.

ALTER TABLE shift_code ALTER COLUMN code TYPE varchar(20);

ALTER TABLE shift_code
    ADD COLUMN start_time_2 time,
    ADD COLUMN end_time_2   time,
    ADD CONSTRAINT shift_code_second_range_complete CHECK ((start_time_2 IS NULL) = (end_time_2 IS NULL)),
    ADD CONSTRAINT shift_code_second_range_needs_first CHECK (start_time_2 IS NULL OR start_time IS NOT NULL);

ALTER TABLE shift_code ADD COLUMN active boolean NOT NULL DEFAULT true;

ALTER TABLE shift_code
    ALTER COLUMN break_min DROP NOT NULL,
    ALTER COLUMN break_min DROP DEFAULT;

ALTER TABLE shift_code
    ALTER COLUMN allowed_qualifications DROP NOT NULL,
    ALTER COLUMN allowed_qualifications DROP DEFAULT;

ALTER TABLE shift_code
    ADD COLUMN all_buildings boolean NOT NULL DEFAULT false,
    ADD CONSTRAINT shift_code_one_or_all_buildings CHECK (NOT (all_buildings AND building_id IS NOT NULL));
