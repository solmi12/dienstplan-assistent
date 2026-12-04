-- Layouts the PDL showed for an import (import of any layout, step C; user decision 2026-11-30: a layout mapped
-- once is remembered for the next file of the same kind, saved automatically with a default name, managing them
-- later). Saved on a successful import with the PDL's layout; tried on the next file when the app's own reading
-- (MediFox) fails, most recently used first. layout = LayoutDto as JSON (Excel terms: rows 1-based, columns "C").

CREATE TABLE import_layout (
    id           uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    home_id      uuid         NOT NULL REFERENCES home (id),
    name         varchar(200) NOT NULL,
    layout       jsonb        NOT NULL,
    created_at   timestamptz  NOT NULL DEFAULT now(),
    last_used_at timestamptz  NOT NULL DEFAULT now(),
    UNIQUE (home_id, layout)                                 -- the same layout is saved once
);

CREATE INDEX import_layout_home ON import_layout (home_id, last_used_at DESC);

ALTER TABLE import_layout ENABLE ROW LEVEL SECURITY;
CREATE POLICY home_isolation ON import_layout
    USING (home_id = current_home_id()) WITH CHECK (home_id = current_home_id());
