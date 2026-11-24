import { Injectable, inject } from '@angular/core';
import Keycloak from 'keycloak-js';
import { APP_SETTINGS } from '../settings';

/**
 * Login with Keycloak (Authorization Code flow + PKCE).
 * init() runs before the app starts: if nobody is logged in, the browser goes to the Keycloak login page
 * and comes back here with a token. The token lives only in memory, never in localStorage.
 */
@Injectable({ providedIn: 'root' })
export class Auth {
  private readonly settings = inject(APP_SETTINGS);
  private readonly keycloak = new Keycloak({
    url: this.settings.keycloakUrl,
    realm: this.settings.realm,
    clientId: this.settings.clientId,
  });

  async init(): Promise<void> {
    await this.keycloak.init({
      onLoad: 'login-required',
      pkceMethod: 'S256',
      checkLoginIframe: false, // the iframe check needs third-party cookies, which modern browsers block
    });
  }

  /** A valid access token. Refreshes it if it expires within 30 s; sends the user to login if that fails. */
  async getToken(): Promise<string> {
    try {
      await this.keycloak.updateToken(30);
    } catch {
      await this.keycloak.login();
    }
    return this.keycloak.token ?? '';
  }

  logout(): Promise<void> {
    return this.keycloak.logout({ redirectUri: window.location.origin });
  }
}
