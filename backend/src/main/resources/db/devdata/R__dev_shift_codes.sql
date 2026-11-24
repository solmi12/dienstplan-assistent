-- Dev profile only: the invented legend of the dev home. Must match the fake-data generator
-- (backend/src/test/java/de/dienstplan/devdata/FakeLegend.java); DevLegendTest checks that.
-- F6, SLa and NFK use the example times from the project plan; the rest is invented.
-- Repeatable migration: re-runs when this file changes; ON CONFLICT keeps the rows in sync.

INSERT INTO shift_code (home_id, code, label, category, kind, start_time, end_time, break_min, hours,
                        counts_for_care, allowed_qualifications, locked, valid_from)
VALUES
  ('a0000000-0000-4000-8000-000000000001', 'F6',  'Frühdienst',            'FRUEH',      'MAIN',   '06:15', '13:45', 30, 7.00,  true,  '{FACHKRAFT,HELFER,AZUBI}', false, '2020-01-01'),
  ('a0000000-0000-4000-8000-000000000001', 'F8',  'Frühdienst kurz',       'FRUEH',      'MAIN',   '08:00', '13:00', 0,  5.00,  true,  '{FACHKRAFT,HELFER,AZUBI}', false, '2020-01-01'),
  ('a0000000-0000-4000-8000-000000000001', 'S',   'Spätdienst',            'SPAET',      'MAIN',   '13:45', '21:15', 30, 7.00,  true,  '{FACHKRAFT,HELFER,AZUBI}', false, '2020-01-01'),
  ('a0000000-0000-4000-8000-000000000001', 'SLa', 'Spätdienst lang',       'SPAET',      'MAIN',   '13:00', '21:30', 30, 8.00,  true,  '{FACHKRAFT,HELFER,AZUBI}', false, '2020-01-01'),
  ('a0000000-0000-4000-8000-000000000001', 'NFK', 'Nachtdienst Fachkraft', 'NACHT',      'MAIN',   '20:45', '06:45', 0,  10.00, true,  '{FACHKRAFT}',              false, '2020-01-01'),
  ('a0000000-0000-4000-8000-000000000001', 'N',   'Nachtdienst',           'NACHT',      'MAIN',   '20:45', '06:45', 0,  10.00, true,  '{FACHKRAFT,HELFER}',       false, '2020-01-01'),
  ('a0000000-0000-4000-8000-000000000001', 'A1',  'Verwaltung PDL',        'VERWALTUNG', 'MAIN',   '08:00', '16:30', 30, 8.00,  false, '{FACHKRAFT}',              false, '2020-01-01'),
  ('a0000000-0000-4000-8000-000000000001', 'QB',  'Qualitätsbeauftragte',  'VERWALTUNG', 'MAIN',   '08:00', '16:30', 30, 8.00,  false, '{FACHKRAFT}',              false, '2020-01-01'),
  ('a0000000-0000-4000-8000-000000000001', 'SCH', 'Schule (Azubi)',        'SCHULE',     'MAIN',   '08:00', '15:30', 30, 7.00,  false, '{AZUBI}',                  true,  '2020-01-01'),
  ('a0000000-0000-4000-8000-000000000001', 'FW',  'Fortbildung',           'SCHULE',     'MAIN',   '08:00', '16:00', 30, 7.50,  false, '{FACHKRAFT,HELFER,AZUBI}', true,  '2020-01-01'),
  ('a0000000-0000-4000-8000-000000000001', 'UR',  'Urlaub',                'ABWESEND',   'MAIN',   NULL,    NULL,    0,  NULL,  false, '{FACHKRAFT,HELFER,AZUBI}', true,  '2020-01-01'),
  ('a0000000-0000-4000-8000-000000000001', 'WF',  'Wunschfrei',            'MARKER',     'MARKER', NULL,    NULL,    0,  0.00,  false, '{FACHKRAFT,HELFER,AZUBI}', false, '2020-01-01'),
  ('a0000000-0000-4000-8000-000000000001', 'X',   'Frei',                  'MARKER',     'MARKER', NULL,    NULL,    0,  0.00,  false, '{FACHKRAFT,HELFER,AZUBI}', false, '2020-01-01')
ON CONFLICT (home_id, code, valid_from) DO UPDATE SET
  label = EXCLUDED.label, category = EXCLUDED.category, kind = EXCLUDED.kind,
  start_time = EXCLUDED.start_time, end_time = EXCLUDED.end_time, break_min = EXCLUDED.break_min,
  hours = EXCLUDED.hours, counts_for_care = EXCLUDED.counts_for_care,
  allowed_qualifications = EXCLUDED.allowed_qualifications, locked = EXCLUDED.locked;
