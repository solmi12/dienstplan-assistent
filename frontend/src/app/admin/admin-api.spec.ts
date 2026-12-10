import { keycloakIdProblem, validateCreateHome } from './admin-api';

describe('admin checks', () => {
  it('accepts a Keycloak id only in the 8-4-4-4-12 form', () => {
    expect(keycloakIdProblem(' d0000000-0000-0000-0000-000000000001 ')).toBe('');
    expect(keycloakIdProblem('')).toBe('Benutzer-ID aus Keycloak fehlt');
    expect(keycloakIdProblem('pdl.test')).toBe(
      'Das ist keine Benutzer-ID aus Keycloak (Form 8-4-4-4-12 Zeichen)',
    );
  });

  it('needs a name and the PDL id for a new home; the address is optional', () => {
    expect(validateCreateHome({ name: ' ', address: '', pdlKeycloakId: '' })).toEqual({
      name: 'Name des Hauses fehlt',
      pdlKeycloakId: 'Benutzer-ID aus Keycloak fehlt',
    });
    expect(
      validateCreateHome({
        name: 'Haus Test',
        address: '',
        pdlKeycloakId: 'd0000000-0000-0000-0000-000000000001',
      }),
    ).toEqual({});
  });
});
