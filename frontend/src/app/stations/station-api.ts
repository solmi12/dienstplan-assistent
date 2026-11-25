import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { Building } from '../employees/employee';
import { APP_SETTINGS } from '../settings';

/** A new station or a new code/name (backend StationRequest). */
export interface StationRequest {
  /** Short code as in the plan cells ("F6 AB"), no spaces */
  code: string;
  name: string;
}

/** Changes to the stations (technical name "buildings"). Only role PDL; the backend refuses everyone else. */
@Injectable({ providedIn: 'root' })
export class StationApi {
  private readonly http = inject(HttpClient);
  private readonly url = `${inject(APP_SETTINGS).apiUrl}/buildings`;

  create(request: StationRequest): Promise<Building> {
    return firstValueFrom(this.http.post<Building>(this.url, request));
  }

  update(id: string, request: StationRequest): Promise<Building> {
    return firstValueFrom(this.http.put<Building>(`${this.url}/${id}`, request));
  }

  /** Refused (409) for the last active station or while active people have it as home station. */
  deactivate(id: string): Promise<Building> {
    return firstValueFrom(this.http.post<Building>(`${this.url}/${id}/deactivate`, null));
  }

  activate(id: string): Promise<Building> {
    return firstValueFrom(this.http.post<Building>(`${this.url}/${id}/activate`, null));
  }
}

export type StationErrors = Partial<Record<keyof StationRequest, string>>;

/** Same checks as the backend (StationRequest), German message next to the field. Empty = fine. */
export function validateStation(v: StationRequest): StationErrors {
  const e: StationErrors = {};
  const code = v.code.trim();
  if (!code) e.code = 'Kürzel fehlt';
  else if (/\s/.test(code)) e.code = 'Kürzel ohne Leerzeichen';
  else if (code.length > 10) e.code = 'Höchstens 10 Zeichen';
  const name = v.name.trim();
  if (!name) e.name = 'Name fehlt';
  else if (name.length > 100) e.name = 'Höchstens 100 Zeichen';
  return e;
}
