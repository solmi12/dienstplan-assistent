import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { APP_SETTINGS } from '../settings';

/** The shifts "kann nur" knows, in the order the backend sends them. */
export type Shift = 'FRUEH' | 'SPAET' | 'NACHT' | 'GETEILT';

export const SHIFTS: { key: Shift; label: string }[] = [
  { key: 'FRUEH', label: 'Früh' },
  { key: 'SPAET', label: 'Spät' },
  { key: 'NACHT', label: 'Nacht' },
  { key: 'GETEILT', label: 'Geteilt' },
];

/**
 * "Kann nur" of one person (GET /api/can-only). No entry = no restriction ("kann alles").
 * confirmed = false: a suggestion learned from an import, the PDL still confirms or changes it.
 */
export interface CanOnly {
  employeeId: string;
  name: string;
  shifts: Shift[];
  confirmed: boolean;
}

/**
 * The two kinds of preference, same shape and endpoints:
 * ONLY = "kann nur" (hard in the rule check once confirmed),
 * LIKES = "lieber" (shown in the app and used by the planner, NOT in the rule check).
 */
export type PreferenceKind = 'ONLY' | 'LIKES';

export const KINDS: Record<
  PreferenceKind,
  { path: string; word: string; title: string; none: string }
> = {
  ONLY: {
    path: 'can-only',
    word: 'kann nur',
    title: '„Kann nur“',
    none: 'Keine Einschränkung (kann alles)',
  },
  LIKES: { path: 'likes', word: 'lieber', title: '„Lieber“', none: 'Keine Vorliebe' },
};

/** "Lieber" has the same shape as "kann nur" (GET /api/likes). */
export type Preference = CanOnly;

/** A row an import wrote or changed (POST /api/imports, preferenceSuggestions). */
export interface PreferenceSuggestion {
  employeeId: string;
  name: string;
  type: PreferenceKind;
  shifts: Shift[];
  /** share of the person's care shifts, rounded down */
  percent: number;
  /** care shifts counted */
  shiftCount: number;
}

/** ONLY ["FRUEH", "SPAET"] -> "kann nur Früh und Spät"; LIKES ["SPAET"] -> "lieber Spät". Fixed order. */
export function preferenceLabel(kind: PreferenceKind, shifts: Shift[]): string {
  const labels = SHIFTS.filter((s) => shifts.includes(s.key)).map((s) => s.label);
  if (labels.length === 0) return kind === 'ONLY' ? 'kann alles' : 'keine Vorliebe';
  const last = labels.pop();
  return `${KINDS[kind].word} ${labels.length ? labels.join(', ') + ' und ' : ''}${last}`;
}

/** ["FRUEH"] -> "kann nur Früh". */
export function canOnlyLabel(shifts: Shift[]): string {
  return preferenceLabel('ONLY', shifts);
}

/** Shifts in the fixed order, without duplicates. */
export function ordered(shifts: Shift[]): Shift[] {
  return SHIFTS.map((s) => s.key).filter((k) => shifts.includes(k));
}

/** "Kann nur" and "lieber": PDL and WBL read, only the PDL changes (the backend checks this again). */
@Injectable({ providedIn: 'root' })
export class CanOnlyApi {
  private readonly http = inject(HttpClient);
  private readonly url = inject(APP_SETTINGS).apiUrl;

  /** Confirms a suggestion (same shifts) or changes it; the answer is always confirmed. */
  set(employeeId: string, shifts: Shift[], kind: PreferenceKind = 'ONLY'): Promise<CanOnly> {
    return firstValueFrom(
      this.http.put<CanOnly>(`${this.url}/employees/${employeeId}/${KINDS[kind].path}`, {
        shifts: ordered(shifts),
      }),
    );
  }

  /** Removes the restriction or the suggestion: the person can work every shift again. */
  remove(employeeId: string, kind: PreferenceKind = 'ONLY'): Promise<void> {
    return firstValueFrom(
      this.http.delete<void>(`${this.url}/employees/${employeeId}/${KINDS[kind].path}`),
    );
  }
}
