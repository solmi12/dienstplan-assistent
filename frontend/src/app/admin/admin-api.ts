import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { APP_SETTINGS } from '../settings';

/** A care home as the Admin sees it (no plan data). GET /api/admin/homes */
export interface AdminHome {
  id: string;
  name: string;
  address: string | null;
  createdAt: string;
  /** number of logins linked to the home */
  users: number;
}

export type LoginRole = 'PDL' | 'WBL' | 'MITARBEITER';
export const LOGIN_ROLES: { value: LoginRole; label: string }[] = [
  { value: 'PDL', label: 'Pflegedienstleitung (PDL)' },
  { value: 'WBL', label: 'Wohnbereichsleitung (WBL)' },
  { value: 'MITARBEITER', label: 'Mitarbeiter/in' },
];

export interface CreateHome {
  name: string;
  address: string;
  pdlKeycloakId: string;
}

export interface LinkUser {
  keycloakId: string;
  role: LoginRole;
}

/** Answer of both POSTs: the login linked to the home. */
export interface Linked {
  homeId: string;
  userId: string;
  keycloakId: string;
  role: string;
}

/** First-run setup, role ADMIN only (the backend checks this again). */
@Injectable({ providedIn: 'root' })
export class AdminApi {
  private readonly http = inject(HttpClient);
  readonly url = `${inject(APP_SETTINGS).apiUrl}/admin/homes`;

  create(request: CreateHome): Promise<Linked> {
    return firstValueFrom(
      this.http.post<Linked>(this.url, {
        name: request.name.trim(),
        address: request.address.trim() || null,
        pdlKeycloakId: request.pdlKeycloakId.trim(),
      }),
    );
  }

  link(homeId: string, request: LinkUser): Promise<Linked> {
    return firstValueFrom(
      this.http.post<Linked>(`${this.url}/${homeId}/users`, {
        keycloakId: request.keycloakId.trim(),
        role: request.role,
      }),
    );
  }
}

const KEYCLOAK_ID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

/** Same check as the backend: German text for the field, '' = fine. */
export function keycloakIdProblem(text: string): string {
  const t = text.trim();
  if (!t) return 'Benutzer-ID aus Keycloak fehlt';
  return KEYCLOAK_ID.test(t)
    ? ''
    : 'Das ist keine Benutzer-ID aus Keycloak (Form 8-4-4-4-12 Zeichen)';
}

export type CreateHomeErrors = Partial<Record<keyof CreateHome, string>>;

export function validateCreateHome(v: CreateHome): CreateHomeErrors {
  const e: CreateHomeErrors = {};
  if (!v.name.trim()) e.name = 'Name des Hauses fehlt';
  const id = keycloakIdProblem(v.pdlKeycloakId);
  if (id) e.pdlKeycloakId = id;
  return e;
}
