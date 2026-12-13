/** A shift code as returned by GET /api/shift-codes (backend ShiftCodeDto). Everything as written in the legend. */
export interface ShiftCode {
  id: string;
  code: string;
  label: string;
  category: ShiftCategory;
  kind: 'MAIN' | 'MARKER';
  /** "06:15:00". The legend writes start = end (e.g. 12:00–12:00) for entries without a time range. */
  start: string | null;
  end: string | null;
  /** Second time range of a split shift (GD), else null */
  start2: string | null;
  end2: string | null;
  /** Break as written in the legend; null = the legend shows none */
  breakMinutes: number | null;
  /** Paid hours as written in the legend ("6.67"); null = the legend shows none. Never recalculated. */
  hours: string | null;
  countsForCare: boolean;
  /** null = not set yet (to be set by the PDL) */
  allowedQualifications: string[] | null;
  buildingId: string | null;
  allBuildings: boolean;
  /** Fixed entry (Urlaub, Schule, ...): never changed by the planner */
  locked: boolean;
  /** "Ganzer Tag – kein Dienst daneben": whoever has this entry gets no other shift that day. Set by the PDL. */
  blocksDay: boolean;
  /** false = retired: hidden from selection, kept in old plans */
  active: boolean;
  validFrom: string;
  validTo: string | null;
  /** What the PDL still has to set: ALLOWED_QUALIFICATIONS and/or BUILDING */
  missingSetup: string[];
  needsSetup: boolean;
  /** Used in a plan: can then only be retired, not deleted */
  usedInPlans: boolean;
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

/**
 * Suggested "Ganzer Tag" for a new code: yes for absences and school (Urlaub, Krank, Schule), else no.
 * Same default as the backend; the PDL may change it (e.g. FW may go together with a shift).
 */
export function defaultBlocksDay(category: ShiftCategory): boolean {
  return category === 'ABWESEND' || category === 'SCHULE';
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

/**
 * Hours exactly as written in the legend, German style: "6.67" -> "6,67 h". No rounding, no calculation.
 * Empty when the legend shows no hours.
 */
export function formatHours(hours: string | number | null | undefined): string {
  if (hours == null || hours === '') return '';
  return `${String(hours).replace('.', ',')} h`;
}

const QUALIFICATION_LABELS: Record<string, string> = {
  FACHKRAFT: 'Fachkraft',
  HELFER: 'Helfer',
  AZUBI: 'Azubi',
};

export function qualificationLabel(q: string): string {
  return QUALIFICATION_LABELS[q] ?? q;
}

const SETUP_LABELS: Record<string, string> = {
  ALLOWED_QUALIFICATIONS: 'Qualifikationen',
  BUILDING: 'Station',
};

/** ["ALLOWED_QUALIFICATIONS", "BUILDING"] -> "Qualifikationen, Station" */
export function missingSetupLabel(missing: string[]): string {
  return missing.map((m) => SETUP_LABELS[m] ?? m).join(', ');
}

/** A piece of the 24-hour bar, in percent of the day. */
export interface DaySegment {
  left: number;
  width: number;
}

/**
 * Where a time range lies on a 0–24 h bar. A range that ends before its start crosses midnight
 * and becomes two pieces (evening + morning). No times, or start = end (legend: no time range) -> no pieces.
 */
export function daySegments(start: string | null, end: string | null): DaySegment[] {
  if (!start || !end) return [];
  const toMin = (t: string) => Number(t.slice(0, 2)) * 60 + Number(t.slice(3, 5));
  const pct = (min: number) => (min / 1440) * 100;
  const s = toMin(start);
  const e = toMin(end);
  if (e === s) return [];
  if (e > s) return [{ left: pct(s), width: pct(e - s) }];
  return [
    { left: pct(s), width: pct(1440 - s) },
    { left: 0, width: pct(e) },
  ].filter((seg) => seg.width > 0);
}

/** All pieces of a code on the 24-hour bar, including the second range of a split shift. */
export function codeSegments(code: Pick<ShiftCode, 'start' | 'end' | 'start2' | 'end2'>): DaySegment[] {
  return [...daySegments(code.start, code.end), ...daySegments(code.start2, code.end2)];
}

/** Today as "YYYY-MM-DD" in local time (toISOString() would use UTC and can be off by one day). */
export function todayIso(now = new Date()): string {
  const pad = (n: number) => String(n).padStart(2, '0');
  return `${now.getFullYear()}-${pad(now.getMonth() + 1)}-${pad(now.getDate())}`;
}
