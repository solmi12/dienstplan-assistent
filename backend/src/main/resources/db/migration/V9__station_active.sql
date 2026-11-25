-- Stations (table building, shown as "Station" to the PDL) are never deleted: old plans still name them.
-- A station that is no longer used is deactivated (user decision 2026-11-26).

ALTER TABLE building ADD COLUMN active boolean NOT NULL DEFAULT true;
