-- V5: titles and contracts are free text, managed by the PDL or read from the MediFox export
-- (user decision 2026-11-25). Only the GROUP is a fixed list, because the rules need it.
--
-- employee:
--   * title: free text exactly as the home writes it ("Krankenschwester/Krankenpfleger", ...). Display only.
--   * staff_group: what the person counts as for the rules. NULL = "Gruppe fehlt", to be set by PDL.
--       FACHKRAFT, HELFER, AZUBI  -> care staff
--       VERWALTUNG                -> administration
--       SONSTIGE                  -> other, never counted for care shifts
--   The old fixed column qualification is converted and dropped.
--
-- contract:
--   * name: free text ("Vollzeit", "Minijob", ...), replaces the fixed column type.
--   * hours + period: exactly as written in the export, never recalculated:
--       "40,00 Std./Woche" -> 40.00 WOCHE,  "104,00 Std./Jahr" -> 104.00 JAHR.
--
-- shift_code.allowed_qualifications may now contain every group.

-- employee ---------------------------------------------------------------------------------------
ALTER TABLE employee
    ADD COLUMN title       text,
    ADD COLUMN staff_group varchar(12)
        CHECK (staff_group IN ('FACHKRAFT', 'HELFER', 'AZUBI', 'VERWALTUNG', 'SONSTIGE'));

UPDATE employee SET
    title = CASE qualification
                WHEN 'PDL' THEN 'PDL'
                WHEN 'STELLV_PDL' THEN 'stellv. PDL'
                WHEN 'WBL' THEN 'WBL'
                WHEN 'PFLEGEFACHKRAFT' THEN 'Pflegefachkraft'
                WHEN 'PFLEGEHILFSKRAFT' THEN 'Pflegehilfskraft'
                WHEN 'AZUBI' THEN 'Azubi'
            END,
    staff_group = CASE qualification
                      WHEN 'PFLEGEHILFSKRAFT' THEN 'HELFER'
                      WHEN 'AZUBI' THEN 'AZUBI'
                      ELSE 'FACHKRAFT'   -- PDL, stellv. PDL, WBL, Pflegefachkraft (CLAUDE.md)
                  END;

ALTER TABLE employee DROP COLUMN qualification;   -- also drops its CHECK

-- contract ---------------------------------------------------------------------------------------
ALTER TABLE contract ADD COLUMN name text;

UPDATE contract SET name = CASE type
                               WHEN 'VOLLZEIT' THEN 'Vollzeit'
                               WHEN 'TEILZEIT' THEN 'Teilzeit'
                               WHEN 'MINIJOB' THEN 'Minijob'
                               WHEN 'AUSBILDUNG' THEN 'Ausbildung'
                           END;

ALTER TABLE contract
    ALTER COLUMN name SET NOT NULL,
    DROP COLUMN type;                               -- also drops its CHECK

ALTER TABLE contract DROP CONSTRAINT contract_weekly_hours_check;   -- max 60 per week no longer fits per year
ALTER TABLE contract RENAME COLUMN weekly_hours TO hours;
ALTER TABLE contract
    ALTER COLUMN hours TYPE numeric(6, 2),
    ADD CONSTRAINT contract_hours_positive CHECK (hours > 0),
    ADD COLUMN period varchar(5) NOT NULL DEFAULT 'WOCHE' CHECK (period IN ('WOCHE', 'JAHR'));
ALTER TABLE contract ALTER COLUMN period DROP DEFAULT;   -- default only for rows that existed before V5

-- shift_code -------------------------------------------------------------------------------------
ALTER TABLE shift_code
    DROP CONSTRAINT shift_code_allowed_qualifications_check,
    ADD CONSTRAINT shift_code_allowed_groups CHECK (allowed_qualifications <@
        ARRAY ['FACHKRAFT', 'HELFER', 'AZUBI', 'VERWALTUNG', 'SONSTIGE']::text[]);
