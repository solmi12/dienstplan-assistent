-- V22: "Plan bearbeiten" for other logins (user decision 2026-11-27: the PDL and anyone she gives the permission).
-- Coordinator choice 2026-12-11 (user may change): only WBL logins can get it (Mitarbeiter cannot see plans); it covers
-- opening a month and setting/clearing entries, not plan suggestions.
-- display_name: the name from the Keycloak token, stored at each login (GET /api/me) so the PDL sees names, not ids;
-- NULL = never logged in yet.
ALTER TABLE app_user
    ADD COLUMN display_name  text,
    ADD COLUMN can_edit_plan boolean NOT NULL DEFAULT false;
