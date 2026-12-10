import { InjectionToken, Provider } from '@angular/core';

/**
 * Settings that differ per installation (dev machine, a care home's own server, ...).
 * They come from public/config.json, which is loaded when the app starts (see main.ts),
 * so the same build can run anywhere: only config.json is edited.
 */
export interface AppSettings {
  /** Keycloak base URL, e.g. http://localhost:8081 */
  keycloakUrl: string;
  realm: string;
  /** Public Keycloak client of this app (PKCE, no secret) */
  clientId: string;
  /** Backend API base URL, e.g. http://localhost:8080/api */
  apiUrl: string;
  /** "dev" shows the "Entwicklungsversion" chip; left out in production (config.json from Caddy) */
  environment?: string;
}

export const APP_SETTINGS = new InjectionToken<AppSettings>('APP_SETTINGS');

export function provideSettings(settings: AppSettings): Provider {
  return { provide: APP_SETTINGS, useValue: settings };
}

/** Loads and checks config.json. Throws an error with a readable (German) message if something is wrong. */
export async function loadSettings(
  url = 'config.json',
  fetchFn: typeof fetch = fetch,
): Promise<AppSettings> {
  let response: Response;
  try {
    response = await fetchFn(url, { cache: 'no-store' }); // always ask the server, never an old browser copy
  } catch {
    throw new Error(`${url} konnte nicht geladen werden (keine Verbindung zum Server).`);
  }
  if (!response.ok) {
    throw new Error(`${url} konnte nicht geladen werden (HTTP ${response.status}).`);
  }
  let raw: unknown;
  try {
    raw = await response.json();
  } catch {
    throw new Error(`${url} ist kein gültiges JSON.`);
  }
  return parseSettings(raw);
}

/** Checks that all settings are present and valid. Lists every problem at once, so it can be fixed in one go. */
export function parseSettings(raw: unknown): AppSettings {
  const obj = (typeof raw === 'object' && raw !== null ? raw : {}) as Record<string, unknown>;
  const problems: string[] = [];

  const text = (key: keyof AppSettings): string => {
    const value = obj[key];
    if (typeof value !== 'string' || value.trim() === '') {
      problems.push(`"${key}" fehlt`);
      return '';
    }
    return value.trim();
  };

  const httpUrl = (key: keyof AppSettings): string => {
    const value = text(key);
    if (value === '') return '';
    let parsed: URL;
    try {
      parsed = new URL(value);
    } catch {
      problems.push(`"${key}" ist keine gültige URL`);
      return '';
    }
    if (parsed.protocol !== 'http:' && parsed.protocol !== 'https:') {
      problems.push(`"${key}" muss mit http:// oder https:// beginnen`);
      return '';
    }
    return value.replace(/\/+$/, ''); // no trailing slash, so "<apiUrl>/me" is always right
  };

  const settings: AppSettings = {
    keycloakUrl: httpUrl('keycloakUrl'),
    realm: text('realm'),
    clientId: text('clientId'),
    apiUrl: httpUrl('apiUrl'),
  };
  if (typeof obj['environment'] === 'string' && obj['environment'].trim()) {
    settings.environment = obj['environment'].trim();
  }

  if (problems.length > 0) {
    throw new Error(`config.json ist fehlerhaft: ${problems.join(', ')}.`);
  }
  return settings;
}
