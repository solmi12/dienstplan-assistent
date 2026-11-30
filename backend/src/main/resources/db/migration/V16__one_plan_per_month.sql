-- At most one plan the app works with per home and month (status CHOSEN or PLANNING). The frontend opens a
-- month automatically on its first entry, so two requests may race; the database decides, the loser gets 409.
-- Older duplicates (none expected) are kept as DRAFT instead of being deleted.

UPDATE schedule s SET status = 'DRAFT'
WHERE s.status IN ('CHOSEN', 'PLANNING')
  AND EXISTS (SELECT 1 FROM schedule n WHERE n.home_id = s.home_id AND n.month = s.month
                AND n.status IN ('CHOSEN', 'PLANNING') AND (n.created_at, n.id) > (s.created_at, s.id));

CREATE UNIQUE INDEX schedule_one_plan_per_month ON schedule (home_id, month) WHERE status IN ('CHOSEN', 'PLANNING');
