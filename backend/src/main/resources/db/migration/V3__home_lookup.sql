-- V3: find the home of a logged-in user.
--
-- The app user cannot read app_user before it knows the home (row-level security, V2).
-- This function runs with the rights of its owner (SECURITY DEFINER), who is not limited by RLS,
-- and returns ONLY the home_id of one Keycloak user, nothing else. NULL if the user has no home
-- (e.g. the provider's Admin, or a login not yet linked to a home).

CREATE FUNCTION home_of_user(p_keycloak_id uuid) RETURNS uuid
    LANGUAGE sql STABLE SECURITY DEFINER
    SET search_path = public, pg_temp
AS $$ SELECT home_id FROM app_user WHERE keycloak_id = p_keycloak_id $$;

REVOKE ALL ON FUNCTION home_of_user(uuid) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION home_of_user(uuid) TO ${app_db_user};
