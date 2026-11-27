import { HttpClient } from '@angular/common/http';
import { fieldErrors } from '../employees/employee-api';
import { errorMessage } from '../shiftcodes/shift-code-api';
import { Injectable, inject } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { StaffGroup } from '../employees/employee';
import { Schedule, isCareShift } from '../schedule/schedule';
import { APP_SETTINGS } from '../settings';
import { ShiftCategory } from '../shiftcodes/shift-code';

/** POST /api/replacements: who could take over the absent person's shifts. Read-only, nothing saved. */
export interface ReplacementRequest {
  /** 1–31 days */
  absentEmployeeId: string;
  dates: string[];
}

export interface ReplacementAnswer {
  results: ReplacementResult[];
}

/** The absent person's shift on that day, times and hours as in the legend. */
export interface ReplacementShift {
  assignmentId: string;
  code: string;
  label: string;
  category: ShiftCategory;
  start: string | null;
  end: string | null;
  /** second range of a split shift, else null */
  start2: string | null;
  end2: string | null;
  hours: number;
  stationCode: string | null;
}

/** One day of the absent person: the shift, the ranked candidates and who is out and why. */
export interface ReplacementResult {
  date: string;
  /** null = no care shift that day; then `note` says why and there are no candidates */
  shift: ReplacementShift | null;
  /** e.g. "Kein Dienst eingetragen", "Kein Dienst (UR)"; null when there is a shift */
  note: string | null;
  /** sorted by the backend: best first, lastResort last */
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
  /**
   * true = the only problem is a confirmed "kann nur" (always sent, false for normal candidates).
   * Such a candidate is the very last option: shown last, as a clear warning, the PDL decides.
   */
  lastResort: boolean;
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

/** The candidates of one day: normal ones by rank, then the emergency ones ("kann nur", PDL decides) by rank. */
export interface OrderedCandidates {
  normal: Candidate[];
  lastResort: Candidate[];
}

/**
 * Keeps the backend's order (lastResort last, then fills staffing, penalty, saldo, name) and splits off
 * the last-resort candidates, so they always show after all others, apart, as a warning.
 */
export function orderCandidates(candidates: Candidate[]): OrderedCandidates {
  return {
    normal: candidates.filter((c) => !c.lastResort),
    lastResort: candidates.filter((c) => c.lastResort),
  };
}

/** Errors of a failed search: per picked day (field "dates[i]") and for the whole selection. */
export interface SearchErrors {
  /** day -> message */
  days: Record<string, string>;
  /** person / day selection as a whole ("absentEmployeeId", "dates") or a general message */
  general: string[];
}

/** Maps the backend's 400 fields back to the days that were sent; anything else is one general message. */
export function searchErrors(error: unknown, sentDates: string[]): SearchErrors {
  const out: SearchErrors = { days: {}, general: [] };
  const fields = fieldErrors(error);
  for (const { field, message } of fields) {
    const m = /^dates\[(\d+)\]$/.exec(field);
    const day = m ? sentDates[Number(m[1])] : undefined;
    if (day) out.days[day] ??= message;
    else if (!out.general.includes(message)) out.general.push(message);
  }
  if (fields.length === 0) out.general.push(errorMessage(error));
  return out;
}
