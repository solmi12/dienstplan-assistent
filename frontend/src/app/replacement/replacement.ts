import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { StaffGroup } from '../employees/employee';
import { Schedule, isCareShift } from '../schedule/schedule';
import { APP_SETTINGS } from '../settings';
import { ShiftCategory } from '../shiftcodes/shift-code';

/** POST /api/replacements: who could take over the absent person's shifts. Read-only, nothing saved. */
export interface ReplacementRequest {
  absentEmployeeId: string;
  dates: string[];
}

export interface ReplacementAnswer {
  results: ReplacementResult[];
}

/** One day of the absent person: the shift, the ranked candidates and who is out and why. */
export interface ReplacementResult {
  date: string;
  shift: {
    assignmentId: string;
    code: string;
    label: string;
    category: ShiftCategory;
    start: string | null;
    end: string | null;
    stationCode: string | null;
  };
  /** sorted by rank, best first */
  candidates: Candidate[];
  excluded: { employeeId: string; name: string; reasons: string[] }[];
}

export interface Candidate {
  employeeId: string;
  name: string;
  group: StaffGroup | null;
  rank: number;
  penalty: number;
  /** balance after taking the shift; null = unknown */
  newSaldo: number | null;
  /** false: the shift would still be short (e.g. a Fachkraft is still missing) */
  fillsStaffing: boolean;
  reasons: Reason[];
}

/** OK = fits, MINUS = counts against (soft), ASK = the PDL should check (e.g. unconfirmed "kann nur"). */
export interface Reason {
  kind: 'OK' | 'MINUS' | 'ASK';
  text: string;
}

/** How many candidates show before "mehr". */
export const TOP = 3;

@Injectable({ providedIn: 'root' })
export class ReplacementApi {
  private readonly http = inject(HttpClient);
  private readonly url = `${inject(APP_SETTINGS).apiUrl}/replacements`;

  find(request: ReplacementRequest): Promise<ReplacementAnswer> {
    return firstValueFrom(this.http.post<ReplacementAnswer>(this.url, request));
  }
}

/** The absent person's care shifts in the month (the days a replacement can be searched for), sorted. */
export function careDays(schedule: Schedule, employeeId: string): string[] {
  const person = schedule.people.find((p) => p.employeeId === employeeId);
  const days = (person?.entries ?? [])
    .filter((e) => !e.fromMark && isCareShift(e))
    .map((e) => e.date);
  return [...new Set(days)].sort();
}
