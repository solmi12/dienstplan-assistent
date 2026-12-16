import { HttpErrorResponse } from '@angular/common/http';
import { contractHours } from '../employees/employee';
import { GridDay, gridDay } from '../plan/month-grid-model';
import { Layout, SavedLayout, SheetPreview } from './import-layout';
import { ShiftCategory } from '../shiftcodes/shift-code';

/** Answer of POST /api/imports/preview (backend ImportPreview). Nothing is saved by the backend. */
export interface ImportPreview {
  /** "2026-12", or null when the file names no month (then there is a MONTH_MISSING question) */
  month: string | null;
  holidays: string[];
  /** false only if a problem has level ERROR; questions do not block */
  canImport: boolean;
  problems: ImportProblem[];
  people: PersonPreview[];
  questions: ImportQuestion[];
  /** where the app read everything (found itself, saved, or as the PDL showed it); null if it found nothing */
  layout?: Layout | null;
  /** top of the sheet that was read (for showing the layout); null if the file is no readable Excel */
  sheet?: SheetPreview | null;
  /** the saved layout the app read the file with; the import uses it again without sending a layout */
  savedLayout?: SavedLayout | null;
  /** photos / PDF: the kept reading, sent instead of the pictures for the month answer and the import; null for Excel */
  readingId?: string | null;
  /**
   * photos / PDF only: unknown codes the AI found in the document's legend, for the PDL to approve or reject
   * (POST /api/imports/code-suggestions). The code's UNKNOWN_CODE question stays until decided.
   */
  codeSuggestions?: CodeSuggestion[];
}

/** An unknown code of the plan as the document's legend explains it (backend ImportPreview.CodeSuggestion). */
export interface CodeSuggestion {
  code: string;
  name: string;
  kind: 'WORK' | 'ABSENCE' | 'FREE';
  /** from kind and times; null = the PDL must choose */
  category: ShiftCategory | null;
  /** "06:00" (the backend may send "06:00:00"); null if the legend gives no times */
  start: string | null;
  end: string | null;
  /** paid hours as written in the legend ("7.50"); null = the PDL enters them */
  hours: string | null;
  blocksDay: boolean;
  /** end before start (overnight) */
  night: boolean;
  /** the legend line as written; shown for checking, never stored */
  legendText: string;
}

/** The PDL's decision on one suggestion (backend CodeDecisions.Decision). */
export interface CodeDecision {
  code: string;
  approve: boolean;
  category?: ShiftCategory;
  hours?: string;
}

export interface ImportProblem {
  level: 'ERROR' | 'WARNING';
  /** e.g. "B13", or null for the whole file */
  cell: string | null;
  message: string;
}

export interface Contract {
  /** As written, 2 decimals with a point: "38.50". Never recalculated. */
  hours: string;
  period: 'WOCHE' | 'JAHR';
}

export type Match = 'KNOWN' | 'SIMILAR' | 'NEW';

export interface PersonPreview {
  /** First Excel row of the person (1-based); also the person's key */
  row: number;
  name: string;
  title: string | null;
  contractText: string | null;
  contract: Contract | null;
  soll: number | null;
  saldoVm: number | null;
  ist: number | null;
  saldo: number | null;
  match: Match;
  /** only for KNOWN */
  employeeId: string | null;
  days: DayPreview[];
}

export interface DayPreview {
  date: string;
  /** shift code as written, or null if the cell is empty */
  code: string | null;
  /** station (AB/NB) or mark (FW) from the rows below */
  marks: string[];
  cell: string;
  /** fill "RRGGBB" of a cell without text whose colour may mean something (question UNKNOWN_COLOUR) */
  colour?: string | null;
}

export type QuestionType =
  | 'MONTH_MISSING'
  | 'LAYOUT_MISSING'
  | 'MONTH_EXISTS'
  | 'NEW_PERSON'
  | 'SIMILAR_PERSON'
  | 'CONTRACT_MISSING'
  | 'CONTRACT_CHANGED'
  | 'UNKNOWN_CODE'
  | 'UNKNOWN_COLOUR'
  | 'UNKNOWN_MARK'
  | 'INACTIVE_STATION'
  | 'ENTRY_CONFLICT'
  | 'OUTSIDE_DATES';

/** Something the PDL must decide. Only the fields of its type are set, the others are null. */
export interface ImportQuestion {
  /** key for the answer at import: "month", "person:6", "code:F9", ... */
  id: string;
  type: QuestionType;
  /** German, ready to show */
  text: string;
  row: number | null;
  name: string | null;
  title: string | null;
  candidates: Candidate[] | null;
  contractText: string | null;
  currentContract: Contract | null;
  code: string | null;
  cells: string[] | null;
  /** ENTRY_CONFLICT only */
  conflict?: EntryConflict | null;
  /** OUTSIDE_DATES only */
  activeDates?: ActiveDates | null;
}

/**
 * OUTSIDE_DATES: the file has entries for an employee on days outside "Aktiv ab / bis". For a similar
 * person there is one per candidate; only the matched one counts. Dates "YYYY-MM-DD".
 */
export interface ActiveDates {
  employeeId: string;
  employeeName: string;
  activeFrom: string;
  /** null = open */
  activeUntil: string | null;
  /** earliest and latest file day outside the dates */
  firstDay: string;
  lastDay: string;
  /** "Aktiv ab / bis" after EXTEND_DATES (worked out by the backend; until null stays open) */
  proposedFrom: string;
  proposedUntil: string | null;
}

/**
 * ENTRY_CONFLICT: the file's cell differs from an entry the PDL made in the app (e.g. Urlaub) for that
 * employee and day. For a similar person there is one per candidate; only the matched one counts.
 */
export interface EntryConflict {
  employeeId: string;
  employeeName: string;
  /** "2027-02-03" */
  date: string;
  /** what the PDL entered in the app, e.g. "UR" / "Urlaub" */
  appCode: string;
  appLabel: string;
  /** the file's code, e.g. "F6" */
  fileCode: string;
  /** always KEEP_APP */
  recommended: string;
}

export interface Candidate {
  employeeId: string;
  name: string;
  active: boolean;
  /** The employee's contract now, or null */
  contract: Contract | null;
  /** true only when the file has a contract and this employee a different one (backend's comparison) */
  contractDiffers: boolean;
}

/** Questions in groups, in the order the PDL should work through them. */
export interface QuestionGroup {
  title: string;
  questions: ImportQuestion[];
}

/** Title of the group with the ENTRY_CONFLICT questions. */
export const CONFLICT_GROUP = 'Einträge in der App';

const GROUPS: { title: string; types: QuestionType[] }[] = [
  { title: 'Monat', types: ['MONTH_MISSING', 'MONTH_EXISTS'] },
  { title: 'Personen', types: ['NEW_PERSON', 'SIMILAR_PERSON', 'OUTSIDE_DATES'] },
  { title: 'Verträge', types: ['CONTRACT_MISSING', 'CONTRACT_CHANGED'] },
  { title: CONFLICT_GROUP, types: ['ENTRY_CONFLICT'] },
  {
    title: 'Schichtcodes und Stationen',
    types: ['UNKNOWN_CODE', 'UNKNOWN_COLOUR', 'UNKNOWN_MARK', 'INACTIVE_STATION'],
  },
];

/** Answered outside the question list: the month with its own input, the layout in the layout form. */
export const OWN_INPUT: QuestionType[] = ['MONTH_MISSING', 'LAYOUT_MISSING'];

/** The conflicts of one person (file row), for "Alle App-Einträge behalten" / "Alle aus der Datei übernehmen". */
export interface ConflictPerson {
  /** "row:9" */
  key: string;
  /** the employee in the app */
  name: string;
  questions: ImportQuestion[];
}

/** ENTRY_CONFLICT questions by person (file row), in the order they come; other questions are ignored. */
export function conflictsByPerson(questions: ImportQuestion[]): ConflictPerson[] {
  const byRow = new Map<string, ConflictPerson>();
  for (const q of questions) {
    if (q.type !== 'ENTRY_CONFLICT') continue;
    const key = `row:${q.row}`;
    const person = byRow.get(key) ?? {
      key,
      name: q.conflict?.employeeName ?? q.name ?? '',
      questions: [],
    };
    person.questions.push(q);
    byRow.set(key, person);
  }
  return [...byRow.values()];
}

export function groupQuestions(questions: ImportQuestion[]): QuestionGroup[] {
  const groups = GROUPS.map((g) => ({
    title: g.title,
    questions: questions.filter((q) => g.types.includes(q.type)),
  }));
  // A type the backend adds later still shows up instead of disappearing.
  const known = [...GROUPS.flatMap((g) => g.types), 'LAYOUT_MISSING'];
  groups.push({
    title: 'Weitere Fragen',
    questions: questions.filter((q) => !known.includes(q.type)),
  });
  return groups.filter((g) => g.questions.length > 0);
}

export const MATCH_LABELS: Record<Match, string> = {
  KNOWN: 'bekannt',
  SIMILAR: 'ähnlich',
  NEW: 'neu',
};

/** "2026-12" -> "Dezember 2026". */
export function monthLabel(month: string): string {
  const [year, m] = month.split('-').map(Number);
  if (!year || !m) return month;
  return new Intl.DateTimeFormat('de-DE', {
    month: 'long',
    year: 'numeric',
    timeZone: 'UTC',
  }).format(new Date(Date.UTC(year, m - 1, 1)));
}

/** "38.50" WOCHE -> "38,50 Std./Woche", as the standard layout writes it (same as the staff list). */
export function contractLabel(c: Contract): string {
  return contractHours(c);
}

/** Hours with two decimals and a comma; empty for null. */
export function hours(value: number | null): string {
  if (value === null || value === undefined) return '';
  return new Intl.NumberFormat('de-DE', {
    minimumFractionDigits: 2,
    maximumFractionDigits: 2,
  }).format(value);
}

/** A column of the plan table (same as a month-grid day). */
export type DayHeader = GridDay;

/** Column heads of the plan table, taken from the dates in the file (not from a calendar of our own). */
export function dayHeaders(people: PersonPreview[], holidays: string[]): DayHeader[] {
  const dates = [...new Set(people.flatMap((p) => p.days.map((d) => d.date)))].sort();
  return dates.map((date) => gridDay(date, holidays));
}

/** The person's days by date, so the table can put each one in its column. */
export function daysByDate(person: PersonPreview): Map<string, DayPreview> {
  return new Map(person.days.map((d) => [d.date, d]));
}

/** German text for a failed upload. */
export function uploadErrorMessage(error: unknown): string {
  if (error instanceof HttpErrorResponse) {
    const detail =
      typeof error.error === 'object' && error.error !== null ? error.error.detail : undefined;
    if (error.status === 0) return 'Keine Verbindung zum Server.';
    if (error.status === 401) return 'Bitte melden Sie sich erneut an.';
    if (error.status === 403) return 'Einen Dienstplan importieren darf nur die PDL.';
    if (error.status === 413) return 'Die Datei ist zu groß (höchstens 10 MB).';
    if (typeof detail === 'string' && detail) return detail;
    if (error.status === 400) return 'Die Datei konnte nicht gelesen werden.';
  }
  return 'Das Hochladen hat nicht geklappt. Bitte erneut versuchen.';
}
