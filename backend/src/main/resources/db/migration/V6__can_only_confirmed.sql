-- "Kann nur" (preference type ONLY): the shifts a person can work (user decision 2026-11-25).
-- Learned from the imported month as a suggestion (confirmed = false); the PDL confirms it (true).
-- value = the shifts, comma separated, e.g. 'FRUEH' or 'FRUEH,SPAET'.

ALTER TABLE preference ADD COLUMN confirmed boolean NOT NULL DEFAULT false;

ALTER TABLE preference
    ADD CONSTRAINT preference_only_shifts CHECK (
        type <> 'ONLY' OR value ~ '^(FRUEH|SPAET|NACHT|GETEILT)(,(FRUEH|SPAET|NACHT|GETEILT))*$');

-- One "kann nur" per person.
CREATE UNIQUE INDEX preference_one_only_per_employee ON preference (home_id, employee_id) WHERE type = 'ONLY';
