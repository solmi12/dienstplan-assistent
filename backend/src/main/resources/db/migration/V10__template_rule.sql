-- Rules the PDL adds from templates (user decision 2026-11-26), as often as she wants, for everybody
-- or one person, each with its own numbers, hard or soft. Like every rule they have a valid-from date:
-- a change is a new version (same series_id) from a date, the version before ends the day before,
-- so old plans keep the rules they were made with. "Removing" a rule = ending it (valid_to).
-- params (JSON): {"count": 6} for MAX_DAYS_IN_ROW / MAX_NIGHTS_IN_ROW / MAX_WEEKENDS_PER_MONTH /
-- FREE_DAYS_AFTER_NIGHTS, {"weekdays": ["WEDNESDAY"]} for NEVER_ON_WEEKDAYS,
-- {"after": "NACHT", "next": "FRUEH"} for NOT_NEXT_DAY.

CREATE TABLE template_rule (
    id          uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    home_id     uuid        NOT NULL REFERENCES home (id),
    series_id   uuid        NOT NULL,
    template    varchar(40) NOT NULL CHECK (template IN ('MAX_DAYS_IN_ROW', 'MAX_NIGHTS_IN_ROW',
                    'MAX_WEEKENDS_PER_MONTH', 'NEVER_ON_WEEKDAYS', 'NOT_NEXT_DAY', 'FREE_DAYS_AFTER_NIGHTS')),
    employee_id uuid,
    params      jsonb       NOT NULL DEFAULT '{}',
    strength    varchar(4)  NOT NULL CHECK (strength IN ('HARD', 'SOFT')),
    weight      smallint    CHECK (weight BETWEEN 1 AND 5),
    valid_from  date        NOT NULL,
    valid_to    date,
    CHECK (strength = 'HARD' OR weight IS NOT NULL),       -- a soft rule needs a weight
    CHECK (valid_to IS NULL OR valid_to >= valid_from),
    UNIQUE (series_id, valid_from),
    FOREIGN KEY (home_id, employee_id) REFERENCES employee (home_id, id)
);

CREATE INDEX template_rule_home ON template_rule (home_id, valid_from);

ALTER TABLE template_rule ENABLE ROW LEVEL SECURITY;
CREATE POLICY home_isolation ON template_rule
    USING (home_id = current_home_id()) WITH CHECK (home_id = current_home_id());
