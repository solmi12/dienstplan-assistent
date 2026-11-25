-- "Ganzer Tag – kein Dienst daneben" (user decision 2026-11-25): a person with such an entry
-- (Urlaub, Krank, Schule) may not get another shift that day. Set by the PDL per code on the
-- Dienste screen. New codes: yes for ABWESEND and SCHULE, else no.
-- FW (Fortbildung intern) may go together with a shift (user decision 2026-11-25), so it starts with no.

ALTER TABLE shift_code ADD COLUMN blocks_day boolean NOT NULL DEFAULT false;

UPDATE shift_code SET blocks_day = true
WHERE category IN ('ABWESEND', 'SCHULE') AND code <> 'FW';
