import { HttpErrorResponse } from '@angular/common/http';
import { Building } from '../employees/employee';
import { fieldErrors } from '../employees/employee-api';
import { germanDate } from './rule-setting-form-model';

/** The shifts staffing is set for (backend StaffingShift). */
export type StaffingShift = 'FRUEH' | 'SPAET' | 'NACHT' | 'GETEILT';

export const STAFFING_SHIFTS: { key: StaffingShift; label: string }[] = [
  { key: 'FRUEH', label: 'Früh' },
  { key: 'SPAET', label: 'Spät' },
  { key: 'NACHT', label: 'Nacht' },
  { key: 'GETEILT', label: 'Geteilt' },
];

/**
 * Staffing of one shift on one station, same every day (GET/PUT /api/staffing-requirements).
 * Below the minimum is a hard violation, below "besser" a soft one. An extra Fachkraft may fill a Helfer place.
 */
export interface StaffingLine {
  id?: string;
  /** null = all stations together (e.g. one night for both) */
  buildingId: string | null;
  category: StaffingShift;
  minFachkraft: number;
  minHelfer: number;
  /** null = not set */
  idealFachkraft: number | null;
  idealHelfer: number | null;
}

/**
 * The staffing list valid on a day (GET /api/staffing-requirements?date=). Old plans are always checked
 * with the list valid then. validFrom null = nothing saved for that day; validTo null = open (no later list).
 */
export interface StaffingList {
  validFrom: string | null;
  validTo: string | null;
  requirements: StaffingLine[];
}

/** PUT /api/staffing-requirements: the whole new list from a day on (the open list ends the day before). */
export interface StaffingSave {
  validFrom: string;
  requirements: StaffingLine[];
}

/** "Gültig ab 01.12.2026 bis 31.12.2026", "Gültig ab 01.12.2026"; '' when nothing was saved for that day. */
export function periodText(list: Pick<StaffingList, 'validFrom' | 'validTo'>): string {
  if (!list.validFrom) return '';
  const to = list.validTo ? ` bis ${germanDate(list.validTo)}` : '';
  return `Gültig ab ${germanDate(list.validFrom)}${to}`;
}

/** "2026-11-27" -> "2026-12-01": the suggested "Gültig ab" for a new list. */
export function firstOfNextMonth(isoDay: string): string {
  const [y, m] = isoDay.split('-').map(Number);
  return m === 12 ? `${y + 1}-01-01` : `${y}-${String(m + 1).padStart(2, '0')}-01`;
}

/**
 * The message for the "Gültig ab" field from a failed save: the 400 field error "validFrom", or the
 * 409 detail ("Es gibt schon eine Besetzung ab …"). '' when the error is about something else.
 */
export function validFromError(error: unknown): string {
  const field = fieldErrors(error).find((f) => f.field === 'validFrom');
  if (field) return field.message;
  if (error instanceof HttpErrorResponse && error.status === 409) {
    const detail = typeof error.error === 'object' && error.error !== null ? error.error.detail : undefined;
    return typeof detail === 'string' && detail ? detail : 'Gültig ab liegt vor einer gespeicherten Besetzung.';
  }
  return '';
}

/** The four inputs of one table row, as typed. All empty = this shift is not set for this station. */
export interface StaffingCells {
  minFachkraft: string;
  minHelfer: string;
  idealFachkraft: string;
  idealHelfer: string;
}

export type CellField = keyof StaffingCells;
export const CELL_FIELDS: CellField[] = ['minFachkraft', 'minHelfer', 'idealFachkraft', 'idealHelfer'];

/** A station's table. `id` null = "Alle Stationen zusammen". */
export interface StationTable {
  id: string | null;
  name: string;
}

/** The whole-home table's name with 0 or 1 stations. */
export const WHOLE_HOME = 'Ganzes Haus';

/** Key of one row in the grid: station id ('' = all stations) and shift. */
export function rowKey(stationId: string | null, shift: StaffingShift): string {
  return `${stationId ?? ''}|${shift}`;
}

/**
 * The tables to show: every active station, then the whole home (like the backend sorts): "Alle Stationen
 * zusammen", or "Ganzes Haus" when there are fewer than 2 station tables (also with no station at all).
 * An inactive station only appears while it still has saved numbers, so saving never drops them silently.
 */
export function stationTables(buildings: Building[], lines: Pick<StaffingLine, 'buildingId'>[] = []): StationTable[] {
  const withNumbers = new Set(lines.map((l) => l.buildingId));
  const stations = buildings
    .filter((b) => b.active || withNumbers.has(b.id))
    .map((b) => ({ id: b.id, name: `${b.name} (${b.code})${b.active ? '' : ' – inaktiv'}` }));
  return [
    ...stations,
    { id: null, name: stations.length < 2 ? WHOLE_HOME : 'Alle Stationen zusammen' },
  ];
}

const EMPTY: StaffingCells = { minFachkraft: '', minHelfer: '', idealFachkraft: '', idealHelfer: '' };

/** Turns the saved lines into the grid of inputs. Rows without a line stay empty (not set). */
export function toGrid(lines: StaffingLine[]): Record<string, StaffingCells> {
  const grid: Record<string, StaffingCells> = {};
  for (const l of lines) {
    grid[rowKey(l.buildingId, l.category)] = {
      minFachkraft: String(l.minFachkraft),
      minHelfer: String(l.minHelfer),
      idealFachkraft: l.idealFachkraft != null ? String(l.idealFachkraft) : '',
      idealHelfer: l.idealHelfer != null ? String(l.idealHelfer) : '',
    };
  }
  return grid;
}

export function cellsOf(grid: Record<string, StaffingCells>, key: string): StaffingCells {
  return grid[key] ?? EMPTY;
}

function isEmpty(c: StaffingCells): boolean {
  return CELL_FIELDS.every((f) => c[f].trim() === '');
}

/** Error messages per row and field: errors[rowKey][field]. */
export type GridErrors = Record<string, Partial<Record<CellField, string>>>;

/**
 * Same checks as the backend: a filled row needs both minimums (0 is fine), whole numbers from 0,
 * and "besser" not below the minimum. Empty rows are fine (not set).
 */
export function validateGrid(grid: Record<string, StaffingCells>): GridErrors {
  const errors: GridErrors = {};
  for (const [key, c] of Object.entries(grid)) {
    if (isEmpty(c)) continue;
    const e: Partial<Record<CellField, string>> = {};
    for (const f of CELL_FIELDS) {
      const v = c[f].trim();
      if (v === '') {
        if (f === 'minFachkraft' || f === 'minHelfer') e[f] = 'Minimum fehlt (0 ist erlaubt)';
      } else if (!/^\d{1,3}$/.test(v)) {
        e[f] = 'Ganze Zahl ab 0';
      }
    }
    for (const [ideal, min] of [
      ['idealFachkraft', 'minFachkraft'],
      ['idealHelfer', 'minHelfer'],
    ] as const) {
      if (!e[ideal] && !e[min] && c[ideal].trim() !== '' && Number(c[ideal]) < Number(c[min])) {
        e[ideal] = 'Nicht unter dem Minimum';
      }
    }
    if (Object.keys(e).length > 0) errors[key] = e;
  }
  return errors;
}

/** The whole list for PUT, in table order. Empty rows are left out (= not set). */
export function toLines(grid: Record<string, StaffingCells>, tables: StationTable[]): StaffingLine[] {
  const lines: StaffingLine[] = [];
  for (const t of tables) {
    for (const s of STAFFING_SHIFTS) {
      const c = cellsOf(grid, rowKey(t.id, s.key));
      if (isEmpty(c)) continue;
      const num = (v: string) => (v.trim() === '' ? null : Number(v.trim()));
      lines.push({
        buildingId: t.id,
        category: s.key,
        minFachkraft: Number(c.minFachkraft.trim()),
        minHelfer: Number(c.minHelfer.trim()),
        idealFachkraft: num(c.idealFachkraft),
        idealHelfer: num(c.idealHelfer),
      });
    }
  }
  return lines;
}

/** Same content (ignores whitespace and rows that are empty on one side only). */
export function sameGrid(a: Record<string, StaffingCells>, b: Record<string, StaffingCells>): boolean {
  const keys = new Set([...Object.keys(a), ...Object.keys(b)]);
  return [...keys].every((k) => CELL_FIELDS.every((f) => cellsOf(a, k)[f].trim() === cellsOf(b, k)[f].trim()));
}

/**
 * GET /api/staffing-requirements/suggestion: counted from all imported months, for the whole home
 * (buildingId null): lowest count seen = minimum, highest = "besser". Only a suggestion, the PDL decides.
 */
export interface StaffingSuggestion {
  /** "2026-12", … ; [] = nothing imported yet */
  months: string[];
  requirements: StaffingLine[];
}

const SHORT_MONTHS = ['Jan', 'Feb', 'Mär', 'Apr', 'Mai', 'Jun', 'Jul', 'Aug', 'Sep', 'Okt', 'Nov', 'Dez'];

/** "2026-12" -> "Dez 2026" */
export function shortMonth(month: string): string {
  const [y, m] = month.split('-').map(Number);
  return y && m >= 1 && m <= 12 ? `${SHORT_MONTHS[m - 1]} ${y}` : month;
}

/** "Aus 2 importierten Monaten (Dez 2026, Jan 2027): …"; "Noch keine importierten Monate." for none. */
export function suggestionText(months: string[]): string {
  if (months.length === 0) return 'Noch keine importierten Monate.';
  const count = months.length === 1 ? '1 importierten Monat' : `${months.length} importierten Monaten`;
  return (
    `Aus ${count} (${months.map(shortMonth).join(', ')}): ` +
    'niedrigste Besetzung = Minimum, höchste = besser. Bitte prüfen.'
  );
}

/**
 * Puts the suggested lines into the grid (rows of the suggestion replace those rows; all other rows,
 * e.g. per station, stay as typed). Nothing is saved: the PDL saves with "Gültig ab".
 */
export function applySuggestion(
  grid: Record<string, StaffingCells>,
  lines: StaffingLine[],
): Record<string, StaffingCells> {
  return { ...grid, ...toGrid(lines) };
}
