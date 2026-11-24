/**
 * Where Keycloak and the backend are. These are the dev values from the contracts in frontend/CLAUDE.md.
 * TODO (packaging milestone): load these at runtime (e.g. /config.json) so the same build runs on a home's own server.
 */
export const AUTH_CONFIG = {
  keycloakUrl: 'http://localhost:8081',
  realm: 'dienstplan',
  clientId: 'dienstplan-frontend', // public client, PKCE, no secret
} as const;

export const API_URL = 'http://localhost:8080/api';
