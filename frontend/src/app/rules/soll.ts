import { monthLabel } from '../import/import-preview';

/** Contract hours are written per week or per year; each period has its own Soll formula. */
export type SollPeriod = 'WOCHE' | 'JAHR';
export const SOLL_PERIODS: { period: SollPeriod; title: string }[] = [
  { period: 'WOCHE', title: 'Verträge in Std./Woche' },
  { period: 'JAHR', title: 'Verträge in Std./Jahr' },
];

/** A confirmed formula (GET /api/soll-formula, PUT answer). formula = name, e.g. WEEKDAYS. */
export interface SollConfirmed {
  period: SollPeriod;
  formula: string;
  label: string;
  validFrom: string;
}

/** GET /api/soll-formula?date=: null = none confirmed (Soll of planned months stays unknown). */
export interface SollCurrent {
  week: SollConfirmed | null;
  year: SollConfirmed | null;
}

export interface SollCandidate {
  formula: string;
  label: string;
  /** person-months whose Soll as read this formula gives (within 0,01) */
  matched: number;
  total: number;
}

/** A person-month the recommended formula misses: Soll as read and as the formula gives it. */
export interface SollMismatch {
  name: string;
  month: string;
  contract: string;
  soll: number;
  computed: number;
}

export interface SollPeriodSuggestion {
  /** person-months with a Soll and one contract of this period the whole month */
  observations: number;
  /** most matches, null = no formula matches any of them */
  recommended: string | null;
  /** every formula of the period, most matches first */
  candidates: SollCandidate[];
  mismatches: SollMismatch[];
}

/** GET /api/soll-formula/suggestion: what the imported months say (nothing is saved). */
export interface SollSuggestion {
  /** imported months looked at, oldest first */
  months: string[];
  week: SollPeriodSuggestion;
  year: SollPeriodSuggestion;
}

export function confirmedOf(
  current: SollCurrent | undefined,
  period: SollPeriod,
): SollConfirmed | null {
  return (period === 'WOCHE' ? current?.week : current?.year) ?? null;
}

export function suggestionOf(
  suggestion: SollSuggestion | undefined,
  period: SollPeriod,
): SollPeriodSuggestion | null {
  return (period === 'WOCHE' ? suggestion?.week : suggestion?.year) ?? null;
}

/** "passt bei 18 von 20"; nothing to compare = "" */
export function matchText(c: SollCandidate): string {
  return c.total ? `passt bei ${c.matched} von ${c.total}` : '';
}

/** The formula to preselect: the confirmed one, else the recommended one, else none. */
export function preselect(
  confirmed: SollConfirmed | null,
  s: SollPeriodSuggestion | null,
): string | null {
  return confirmed?.formula ?? s?.recommended ?? null;
}

/**
 * "Gültig ab" to offer: after a confirmed formula the 1st of next month (an earlier date than the latest
 * change is refused); without one the 1st of the oldest imported month (it only fills months without a Soll).
 */
export function defaultValidFrom(
  confirmed: SollConfirmed | null,
  months: string[],
  today: string,
): string {
  if (!confirmed && months.length) return `${months[0]}-01`;
  const [y, m] = today.split('-').map(Number);
  const next = m === 12 ? `${y + 1}-01` : `${y}-${String(m + 1).padStart(2, '0')}`;
  return confirmed && confirmed.validFrom > `${next}-01` ? confirmed.validFrom : `${next}-01`;
}

/** "Oktober 2026 – Dezember 2026" (or one month) */
export function monthsText(months: string[]): string {
  if (!months.length) return '';
  const first = monthLabel(months[0]);
  return months.length === 1 ? first : `${first} – ${monthLabel(months[months.length - 1])}`;
}

/** Hours as in the plan: "154,00" */
export function hoursText(h: number): string {
  return Number(h).toLocaleString('de-DE', { minimumFractionDigits: 2, maximumFractionDigits: 2 });
}
