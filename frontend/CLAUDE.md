# Frontend (Angular PWA)

## Scope
- Work ONLY inside frontend/. Never edit backend/, docker-compose.yml, or the root CLAUDE.md.
- Angular (latest stable), TypeScript, standalone components, Angular PWA.
- Login via Keycloak (keycloak-js or angular-oauth2-oidc), realm `dienstplan`.

## Contracts with the backend (do not change from this side)
- Keycloak: http://localhost:8081, realm `dienstplan`, public client for the SPA
  (PKCE, no secret). Roles: PDL, WBL, MITARBEITER, ADMIN.
- Backend API: http://localhost:8080/api (REST + JSON). OpenAPI spec at /v3/api-docs.
- First goal: log in, call GET /api/me, show name and role.
- If the backend or Keycloak is missing something, tell me. Do not work around it.

## Git
you are not able to commit or push anything ask me when finish and discuss with me about project and i am going to push manually
