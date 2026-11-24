/** A shift code as returned by GET /api/shift-codes (backend ShiftCodeDto). */
export interface ShiftCode {
  id: string;
  code: string;
  label: string;
  category: ShiftCategory;
  kind: 'MAIN' | 'MARKER';
  /** "06:15:00", null for codes without times (Urlaub, Frei, ...) */
  start: string | null;
  end: string | null;
  breakMinutes: number;
  /** Paid hours from the MediFox legend. null/missing = the worker's daily target (Urlaub). Never recalculated. */
  hours?: number | null;
  countsForCare: boolean;
  allowedQualifications: string[];
  locked: boolean;
  buildingId: string | null;
  validFrom: string;
  validTo: string | null;
}

export type ShiftCategory = 'FRUEH' | 'SPAET' | 'NACHT' | 'GETEILT' | 'VERWALTUNG' | 'SCHULE' | 'ABWESEND' | 'MARKER';

export interface CategoryInfo {
  key: ShiftCategory;
  label: string;
  color: string;
}

/** Categories in legend order (same order as the backend enum), with a color each. */
export const CATEGORIES: CategoryInfo[] = [
  { key: 'FRUEH', label: 'Frühdienst', color: '#e3a21a' },
  { key: 'SPAET', label: 'Spätdienst', color: '#e0703c' },
  { key: 'NACHT', label: 'Nachtdienst', color: '#5b6ee1' },
  { key: 'GETEILT', label: 'Geteilter Dienst', color: '#c25bb5' },
  { key: 'VERWALTUNG', label: 'Verwaltung', color: '#0f8a7e' },
  { key: 'SCHULE', label: 'Schule & Fortbildung', color: '#8b5cf6' },
  { key: 'ABWESEND', label: 'Abwesenheit', color: '#7d8c87' },
  { key: 'MARKER', label: 'Markierungen', color: '#a3b0ab' },
];

export interface CategoryGroup extends CategoryInfo {
  codes: ShiftCode[];
}

/** Groups codes by category in legend order; empty categories are left out. Order inside a group is kept. */
export function groupByCategory(codes: ShiftCode[]): CategoryGroup[] {
  return CATEGORIES.map((c) => ({ ...c, codes: codes.filter((s) => s.category === c.key) })).filter(
    (g) => g.codes.length > 0,
  );
}

/** "06:15:00" -> "06:15" */
export function formatTime(time: string | null): string {
  return time ? time.slice(0, 5) : '';
}

const HOURS = new Intl.NumberFormat('de-DE', { minimumFractionDigits: 2, maximumFractionDigits: 2 });

/** 7 -> "7,00 h"; no value -> "Soll" (the worker's daily target). Shows the legend value as is. */
export function formatHours(hours: number | null | undefined): string {
  return hours == null ? 'Soll' : `${HOURS.format(hours)} h`;
}

const QUALIFICATION_LABELS: Record<string, string> = {
  FACHKRAFT: 'Fachkraft',
  HELFER: 'Helfer',
  AZUBI: 'Azubi',
};

export function qualificationLabel(q: string): string {
  return QUALIFICATION_LABELS[q] ?? q;
}

/** A piece of the 24-hour bar, in percent of the day. */
export interface DaySegment {
  left: number;
  width: number;
}

/**
 * Where the shift lies on a 0–24 h bar. A shift that ends at or before its start crosses midnight
 * and becomes two pieces (evening + morning). No times -> no pieces.
 */
export function daySegments(start: string | null, end: string | null): DaySegment[] {
  if (!start || !end) return [];
  const toMin = (t: string) => Number(t.slice(0, 2)) * 60 + Number(t.slice(3, 5));
  const pct = (min: number) => (min / 1440) * 100;
  const s = toMin(start);
  const e = toMin(end);
  if (e > s) return [{ left: pct(s), width: pct(e - s) }];
  return [
    { left: pct(s), width: pct(1440 - s) },
    { left: 0, width: pct(e) },
  ].filter((seg) => seg.width > 0);
}

/** Today as "YYYY-MM-DD" in local time (toISOString() would use UTC and can be off by one day). */
export function todayIso(now = new Date()): string {
  const pad = (n: number) => String(n).padStart(2, '0');
  return `${now.getFullYear()}-${pad(now.getMonth() + 1)}-${pad(now.getDate())}`;
}
