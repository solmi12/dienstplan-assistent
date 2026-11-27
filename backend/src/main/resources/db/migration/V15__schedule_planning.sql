-- Plan editing (user decision 2026-11-27): the PDL opens a month in the app before any import, e.g. to
-- enter Urlaub or Wunschfrei for next month. Such a plan has status PLANNING (CHOSEN = imported).
-- A month has at most one plan the app works with: CHOSEN or PLANNING (checked by the services).

ALTER TABLE schedule
    DROP CONSTRAINT schedule_status_check,
    ADD CONSTRAINT schedule_status_check CHECK (status IN ('DRAFT', 'SUGGESTION', 'CHOSEN', 'PLANNING'));
