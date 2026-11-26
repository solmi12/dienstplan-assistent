-- "Lieber" (preference type LIKES), user decision 2026-11-27: same format as "kann nur" (V6),
-- e.g. 'SPAET' or 'FRUEH,SPAET', one per person, learned as a suggestion or set by the PDL.
ALTER TABLE preference
    ADD CONSTRAINT preference_likes_shifts CHECK (
        type <> 'LIKES' OR value ~ '^(FRUEH|SPAET|NACHT|GETEILT)(,(FRUEH|SPAET|NACHT|GETEILT))*$');

CREATE UNIQUE INDEX preference_one_likes_per_employee ON preference (home_id, employee_id) WHERE type = 'LIKES';
