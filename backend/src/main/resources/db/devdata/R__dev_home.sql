-- Dev profile only (see application.yml): one invented home, linked to the Keycloak test users.
-- Repeatable migration (R__): runs again whenever this file changes, so every insert is idempotent.
-- Fixed IDs: the keycloak_id values are the fixed user IDs in keycloak/realm-dienstplan.json.
-- admin.test is deliberately NOT linked: the provider's Admin belongs to no home.

INSERT INTO home (id, name, address)
VALUES ('a0000000-0000-4000-8000-000000000001', 'Seniorenzentrum Musterstadt (Testdaten)', 'Musterweg 1, 00000 Musterstadt')
ON CONFLICT (id) DO NOTHING;

INSERT INTO building (id, home_id, code, name)
VALUES ('b0000000-0000-4000-8000-000000000001', 'a0000000-0000-4000-8000-000000000001', 'AB', 'Altbau'),
       ('b0000000-0000-4000-8000-000000000002', 'a0000000-0000-4000-8000-000000000001', 'NB', 'Neubau')
ON CONFLICT (id) DO NOTHING;

INSERT INTO app_user (home_id, keycloak_id, role)
VALUES ('a0000000-0000-4000-8000-000000000001', 'd0000000-0000-4000-8000-000000000001', 'PDL'),         -- pdl.test
       ('a0000000-0000-4000-8000-000000000001', 'd0000000-0000-4000-8000-000000000002', 'WBL'),         -- wbl.test
       ('a0000000-0000-4000-8000-000000000001', 'd0000000-0000-4000-8000-000000000003', 'MITARBEITER')  -- mitarbeiter.test
ON CONFLICT (keycloak_id) DO NOTHING;
