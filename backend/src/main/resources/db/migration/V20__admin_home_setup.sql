-- V20: first-run setup of a home by the provider's Admin (Keycloak role ADMIN, no home of their own).
--
-- Row-level security (V2) rightly lets a user without a home see and write nothing. Setting up a home is the one
-- thing that must happen before there is a home, so it goes through these functions only. Like home_of_user (V3)
-- they run with the rights of their owner (SECURITY DEFINER, not limited by RLS) and each does exactly one narrow
-- job. The app calls them only from the ADMIN endpoints (/api/admin/homes).
-- Audit rows: user_id NULL (the Admin is no app_user of the home), the Admin's Keycloak id in after.by.

-- A new home with its first PDL: (home id, app_user id). Fails on a Keycloak user already linked to a home
-- (keycloak_id is unique).
CREATE FUNCTION admin_create_home(p_name text, p_address text, p_pdl uuid, p_admin uuid)
    RETURNS TABLE (home_id uuid, user_id uuid)
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path = public, pg_temp
AS $$
DECLARE
    v_home uuid;
    v_user uuid;
BEGIN
    INSERT INTO home (name, address) VALUES (p_name, p_address) RETURNING id INTO v_home;
    INSERT INTO app_user (home_id, keycloak_id, role) VALUES (v_home, p_pdl, 'PDL') RETURNING id INTO v_user;
    INSERT INTO audit_log (home_id, user_id, action, entity, entity_id, after)
    VALUES (v_home, NULL, 'CREATE', 'home', v_home,
            jsonb_build_object('name', p_name, 'address', p_address, 'pdl', p_pdl, 'by', p_admin));
    RETURN QUERY SELECT v_home, v_user;
END
$$;

-- One more login for an existing home (PDL, WBL or MITARBEITER). NULL if there is no such home.
CREATE FUNCTION admin_link_user(p_home uuid, p_keycloak_id uuid, p_role text, p_admin uuid) RETURNS uuid
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path = public, pg_temp
AS $$
DECLARE
    v_user uuid;
BEGIN
    IF NOT EXISTS (SELECT 1 FROM home WHERE id = p_home) THEN
        RETURN NULL;
    END IF;
    INSERT INTO app_user (home_id, keycloak_id, role) VALUES (p_home, p_keycloak_id, p_role) RETURNING id INTO v_user;
    INSERT INTO audit_log (home_id, user_id, action, entity, entity_id, after)
    VALUES (p_home, NULL, 'CREATE', 'app_user', v_user,
            jsonb_build_object('keycloakId', p_keycloak_id, 'role', p_role, 'by', p_admin));
    RETURN v_user;
END
$$;

-- Every home with the number of linked logins: names only, never any plan or employee data.
CREATE FUNCTION admin_list_homes()
    RETURNS TABLE (id uuid, name text, address text, created_at timestamptz, users bigint)
    LANGUAGE sql STABLE SECURITY DEFINER
    SET search_path = public, pg_temp
AS $$
    SELECT h.id, h.name, h.address, h.created_at, (SELECT count(*) FROM app_user u WHERE u.home_id = h.id)
    FROM home h ORDER BY h.name, h.created_at
$$;

REVOKE ALL ON FUNCTION admin_create_home(text, text, uuid, uuid) FROM PUBLIC;
REVOKE ALL ON FUNCTION admin_link_user(uuid, uuid, text, uuid) FROM PUBLIC;
REVOKE ALL ON FUNCTION admin_list_homes() FROM PUBLIC;
GRANT EXECUTE ON FUNCTION admin_create_home(text, text, uuid, uuid) TO ${app_db_user};
GRANT EXECUTE ON FUNCTION admin_link_user(uuid, uuid, text, uuid) TO ${app_db_user};
GRANT EXECUTE ON FUNCTION admin_list_homes() TO ${app_db_user};
