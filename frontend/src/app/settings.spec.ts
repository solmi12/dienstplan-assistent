import { loadSettings, parseSettings } from './settings';

const VALID = {
  keycloakUrl: 'http://localhost:8081',
  realm: 'dienstplan',
  clientId: 'dienstplan-frontend',
  apiUrl: 'http://localhost:8080/api',
};

describe('parseSettings', () => {
  it('accepts a complete config', () => {
    expect(parseSettings(VALID)).toEqual(VALID);
  });

  it('keeps "environment" only when given (dev chip)', () => {
    expect(parseSettings({ ...VALID, environment: ' dev ' }).environment).toBe('dev');
    expect('environment' in parseSettings({ ...VALID, environment: '' })).toBe(false);
  });

  it('removes trailing slashes and spaces from URLs', () => {
    const s = parseSettings({
      ...VALID,
      keycloakUrl: ' https://login.heim.de/ ',
      apiUrl: 'https://heim.de/api//',
    });
    expect(s.keycloakUrl).toBe('https://login.heim.de');
    expect(s.apiUrl).toBe('https://heim.de/api');
  });

  it('lists every missing value at once', () => {
    expect(() => parseSettings({ keycloakUrl: VALID.keycloakUrl, realm: '' })).toThrow(
      'config.json ist fehlerhaft: "realm" fehlt, "clientId" fehlt, "apiUrl" fehlt.',
    );
  });

  it('rejects URLs that are not http or https', () => {
    expect(() => parseSettings({ ...VALID, apiUrl: 'localhost:8080' })).toThrow(
      '"apiUrl" muss mit http:// oder https:// beginnen',
    );
    expect(() => parseSettings({ ...VALID, keycloakUrl: 'kein link' })).toThrow(
      '"keycloakUrl" ist keine gültige URL',
    );
  });

  it('rejects something that is not an object', () => {
    expect(() => parseSettings(null)).toThrow('"keycloakUrl" fehlt');
    expect(() => parseSettings('text')).toThrow('"keycloakUrl" fehlt');
  });
});

describe('loadSettings', () => {
  const respond =
    (body: string, status = 200) =>
    () =>
      Promise.resolve(new Response(body, { status }));

  it('loads config.json without using the browser cache', async () => {
    const fetchFn = vi.fn(respond(JSON.stringify(VALID)));
    await expect(loadSettings('config.json', fetchFn)).resolves.toEqual(VALID);
    expect(fetchFn).toHaveBeenCalledWith('config.json', { cache: 'no-store' });
  });

  it('explains a missing file', async () => {
    await expect(loadSettings('config.json', respond('', 404))).rejects.toThrow(
      'config.json konnte nicht geladen werden (HTTP 404).',
    );
  });

  it('explains broken JSON', async () => {
    await expect(loadSettings('config.json', respond('{ kaputt'))).rejects.toThrow(
      'config.json ist kein gültiges JSON.',
    );
  });

  it('explains a network error', async () => {
    const offline = () => Promise.reject(new TypeError('Failed to fetch'));
    await expect(loadSettings('config.json', offline)).rejects.toThrow(
      'keine Verbindung zum Server',
    );
  });
});
