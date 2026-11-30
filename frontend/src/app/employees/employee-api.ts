import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { APP_SETTINGS } from '../settings';
import { ContractPeriod, Employee, StaffGroup } from './employee';

/** A contract as the PDL enters it (backend ContractRequest). */
export interface ContractRequest {
  name: string;
  /** As written, with a point: "40.00". Never recalculated. */
  hours: string;
  period: ContractPeriod;
  /** "YYYY-MM-DD" */
  validFrom: string;
}

/** What the PDL sends to create or change a person (backend EmployeeRequest). */
export interface EmployeeRequest {
  name: string;
  title: string | null;
  /** null = "Gruppe fehlt" */
  group: StaffGroup | null;
  homeBuildingId: string | null;
  /** Stations the person also works in (without the home station). Always sent: [] removes all. */
  otherBuildingIds: string[];
  /** Only when creating; changes later go through "Neuer Vertrag". */
  contract: ContractRequest | null;
  /** Only when creating ("Aktiv ab", required); changes later go through setActiveDates. */
  activeFrom?: string;
  /** Only when creating; null = open */
  activeUntil?: string | null;
}

/** "Aktiv ab" / "Aktiv bis" (backend PUT /employees/{id}/active-dates). */
export interface ActiveDatesRequest {
  activeFrom: string;
  /** null = open */
  activeUntil: string | null;
}

/** Changes to the staff list. Only role PDL may call these; the backend refuses everyone else. */
@Injectable({ providedIn: 'root' })
export class EmployeeApi {
  private readonly http = inject(HttpClient);
  private readonly url = `${inject(APP_SETTINGS).apiUrl}/employees`;

  create(request: EmployeeRequest): Promise<Employee> {
    return firstValueFrom(this.http.post<Employee>(this.url, request));
  }

  /** Name, title, group and building. Send contract = null. */
  update(id: string, request: EmployeeRequest): Promise<Employee> {
    return firstValueFrom(this.http.put<Employee>(`${this.url}/${id}`, request));
  }

  /** A new contract from a date; the previous one ends the day before (old months keep their hours). */
  addContract(id: string, request: ContractRequest): Promise<Employee> {
    return firstValueFrom(this.http.post<Employee>(`${this.url}/${id}/contracts`, request));
  }

  /** "Aktiv ab" / "Aktiv bis". Days outside them cannot be planned; old plans stay as they are. */
  setActiveDates(id: string, request: ActiveDatesRequest): Promise<Employee> {
    return firstValueFrom(this.http.put<Employee>(`${this.url}/${id}/active-dates`, request));
  }

  /** "Aktiv bis" = today: from tomorrow on not planned, kept in old plans. There is no delete. */
  deactivate(id: string): Promise<Employee> {
    return firstValueFrom(this.http.post<Employee>(`${this.url}/${id}/deactivate`, null));
  }

  /** Clears "Aktiv bis". */
  activate(id: string): Promise<Employee> {
    return firstValueFrom(this.http.post<Employee>(`${this.url}/${id}/activate`, null));
  }
}

/** One message per field from a 400 answer: [{ field: "contract.hours", message: "..." }]. */
export function fieldErrors(error: unknown): { field: string; message: string }[] {
  if (!(error instanceof HttpErrorResponse) || error.status !== 400) return [];
  const errors =
    typeof error.error === 'object' && error.error !== null ? error.error.errors : undefined;
  return Array.isArray(errors)
    ? errors.filter((e) => typeof e?.field === 'string' && typeof e?.message === 'string')
    : [];
}
