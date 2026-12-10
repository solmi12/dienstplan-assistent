-- Soll formula per home and contract period (user decision 2026-11-30): for months the app plans itself, Soll is
-- calculated with the formula LEARNED from the imported months and confirmed by the PDL. One row per change:
-- valid_from .. valid_to (null = open); a new row ends the open one the day before. formula = name of
-- de.dienstplan.balance.SollFormula (e.g. WEEKDAYS); no row = no Soll for planned months (the PDL is asked).

CREATE TABLE soll_formula (
    id         uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    home_id    uuid        NOT NULL REFERENCES home (id),
    period     varchar(5)  NOT NULL CHECK (period IN ('WOCHE', 'JAHR')),
    formula    varchar(30) NOT NULL,
    valid_from date        NOT NULL,
    valid_to   date,
    created_at timestamptz NOT NULL DEFAULT now(),
    CHECK (valid_to IS NULL OR valid_to >= valid_from),
    UNIQUE (home_id, period, valid_from)
);

ALTER TABLE soll_formula ENABLE ROW LEVEL SECURITY;
CREATE POLICY home_isolation ON soll_formula
    USING (home_id = current_home_id()) WITH CHECK (home_id = current_home_id());
