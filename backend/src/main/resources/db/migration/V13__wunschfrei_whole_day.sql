-- Wunschfrei (legend code WF "Wunsch Frei", category MARKER) is a fixed whole-day entry like Urlaub
-- (user decision 2026-11-27): the PDL enters it, no shift next to it, the planner never changes it.
-- New WF codes get locked = yes and blocks_day = yes (LegendCsv, ShiftCode). Existing rows:

-- locked is never set by the PDL (it follows from the code), so every WF row becomes a fixed entry.
UPDATE shift_code SET locked = true
WHERE code = 'WF' AND category = 'MARKER' AND NOT locked;

-- blocks_day is a PDL setting: only rows still at the old default (no) that the PDL never created or
-- edited (no audit entry for the code) are changed. A WF the PDL saved herself keeps her value.
UPDATE shift_code s SET blocks_day = true
WHERE s.code = 'WF' AND s.category = 'MARKER' AND NOT s.blocks_day
  AND NOT EXISTS (SELECT 1 FROM audit_log a WHERE a.entity = 'shift_code' AND a.entity_id = s.id);
