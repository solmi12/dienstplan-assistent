import { AppSettings, provideSettings } from '../settings';

/** Settings used in unit tests (no real Keycloak or backend is contacted). */
export const TEST_SETTINGS: AppSettings = {
  keycloakUrl: 'http://keycloak.test',
  realm: 'test-realm',
  clientId: 'test-client',
  apiUrl: 'http://backend.test/api',
};

export const provideTestSettings = () => provideSettings(TEST_SETTINGS);
