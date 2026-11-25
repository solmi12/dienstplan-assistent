import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { APP_SETTINGS } from '../settings';
import { ShiftCategory, ShiftCode } from './shift-code';

/** What the PDL sends to create or change a code (backend ShiftCodeRequest). */
export interface ShiftCodeRequest {
  code: string;
  label: string;
  category: ShiftCategory;
  start: string | null;
  end: string | null;
  start2: string | null;
  end2: string | null;
  breakMinutes: number | null;
  /** As written in the legend, e.g. "7.00"; null = none */
  hours: string | null;
  countsForCare: boolean;
  /** "Ganzer Tag – kein Dienst daneben"; always sent, so the backend default never decides silently */
  blocksDay: boolean;
  /** null = not set yet */
  allowedQualifications: string[] | null;
  buildingId: string | null;
  allBuildings: boolean;
  /** "YYYY-MM-DD": from when this version applies */
  validFrom: string;
}

/** Changes to the legend. Only role PDL may call these; the backend refuses everyone else. */
@Injectable({ providedIn: 'root' })
export class ShiftCodeApi {
  private readonly http = inject(HttpClient);
  private readonly url = `${inject(APP_SETTINGS).apiUrl}/shift-codes`;

  create(request: ShiftCodeRequest): Promise<ShiftCode> {
    return firstValueFrom(this.http.post<ShiftCode>(this.url, request));
  }

  /** Same "valid from" = change in place; later "valid from" = new version from that day. */
  update(id: string, request: ShiftCodeRequest): Promise<ShiftCode> {
    return firstValueFrom(this.http.put<ShiftCode>(`${this.url}/${id}`, request));
  }

  retire(id: string): Promise<ShiftCode> {
    return firstValueFrom(this.http.post<ShiftCode>(`${this.url}/${id}/retire`, null));
  }

  activate(id: string): Promise<ShiftCode> {
    return firstValueFrom(this.http.post<ShiftCode>(`${this.url}/${id}/activate`, null));
  }

  /** Only possible if no plan ever used the code; otherwise retire it. */
  delete(id: string): Promise<void> {
    return firstValueFrom(this.http.delete<void>(`${this.url}/${id}`));
  }
}

/** A readable German message for a failed call (the backend sends it as "detail", RFC 9457). */
export function errorMessage(error: unknown): string {
  if (error instanceof HttpErrorResponse) {
    const detail = typeof error.error === 'object' && error.error !== null ? error.error.detail : undefined;
    if (error.status === 403) return 'Dafür fehlt Ihnen die Berechtigung (nur PDL).';
    if (error.status === 0) return 'Keine Verbindung zum Server.';
    if (typeof detail === 'string' && detail && detail !== 'Invalid request content.') return detail;
    if (error.status === 400) return 'Die Eingaben sind unvollständig oder ungültig.';
  }
  return 'Speichern hat nicht geklappt. Bitte erneut versuchen.';
}
