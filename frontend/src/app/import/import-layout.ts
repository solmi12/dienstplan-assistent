/**
 * Where everything is in the plan sheet, as the PDL sees it in Excel (backend LayoutDto): rows 1-based,
 * columns as letters. The preview returns what the app found; the PDL corrects it and sends it back as
 * part "layout" of the preview and the import (import of any layout, step E).
 */
export interface Layout {
  /** null = the sheet the app picks */
  sheet: string | null;
  dayHeaderRow: number | null;
  firstDayColumn: string | null;
  weekdayRow: number | null;
  /** with nameColumn = last name; null = first and last name in one cell (the usual case) */
  firstNameColumn?: string | null;
  nameColumn: string | null;
  firstPersonRow: number | null;
  /** null = until a line that is no person */
  lastPersonRow: number | null;
  /** 1-10, null = automatic (standard layout blocks) */
  rowsPerPerson: number | null;
  title: LayoutField | null;
  contract: LayoutField | null;
  soll: LayoutField | null;
  saldoVm: LayoutField | null;
  ist: LayoutField | null;
  saldo: LayoutField | null;
}

/** A value in the person's rows: column, and row 1 = the name row; contract row null = any row that looks like one. */
export interface LayoutField {
  column: string;
  row: number | null;
}

/** The top of the sheet the app read (at most 200 rows × 60 columns), as text. */
export interface SheetPreview {
  name: string;
  sheetNames: string[];
  rowCount: number;
  /** index 0 = row 1; rows may be shorter (trailing empty cells left out) */
  rows: string[][];
}

/** A layout the PDL showed for an earlier file, saved by the app. */
export interface SavedLayout {
  id: string;
  name: string;
}

export const MAX_ROWS_PER_PERSON = 10;

export type PlainKey =
  | 'dayHeaderRow'
  | 'firstDayColumn'
  | 'weekdayRow'
  | 'nameColumn'
  | 'firstNameColumn'
  | 'firstPersonRow'
  | 'lastPersonRow'
  | 'rowsPerPerson';
export type ValueKey = 'title' | 'contract' | 'soll' | 'saldoVm' | 'ist' | 'saldo';

/** The form while the PDL fills it in: everything as typed. */
export interface LayoutDraft {
  sheet: string | null;
  plain: Record<PlainKey, string>;
  values: Record<ValueKey, { column: string; row: string }>;
}

export interface PlainField {
  key: PlainKey;
  label: string;
  kind: 'row' | 'column' | 'count';
  required: boolean;
  hint?: string;
}

/** In the order the form shows them. */
export const PLAIN_FIELDS: PlainField[] = [
  { key: 'dayHeaderRow', label: 'Zeile mit den Tagen', kind: 'row', required: true },
  { key: 'firstDayColumn', label: 'Spalte von Tag 1', kind: 'column', required: true },
  { key: 'nameColumn', label: 'Spalte mit den Namen', kind: 'column', required: true },
  { key: 'firstPersonRow', label: 'Erste Zeile der ersten Person', kind: 'row', required: true },
  {
    key: 'firstNameColumn',
    label: 'Spalte mit den Vornamen',
    kind: 'column',
    required: false,
    hint: 'nur wenn Vor- und Nachname getrennt stehen (dann Namen = Nachname)',
  },
  {
    key: 'weekdayRow',
    label: 'Zeile mit den Wochentagen',
    kind: 'row',
    required: false,
    hint: 'leer = keine',
  },
  {
    key: 'rowsPerPerson',
    label: 'Zeilen pro Person',
    kind: 'count',
    required: false,
    hint: 'leer = automatisch (Standardaufbau)',
  },
  {
    key: 'lastPersonRow',
    label: 'Letzte Zeile der letzten Person',
    kind: 'row',
    required: false,
    hint: 'leer = bis zur ersten Zeile ohne Person',
  },
];

export const VALUE_FIELDS: { key: ValueKey; label: string }[] = [
  { key: 'contract', label: 'Vertrag' },
  { key: 'title', label: 'Titel' },
  { key: 'soll', label: 'Soll' },
  { key: 'saldoVm', label: 'Saldo VM' },
  { key: 'ist', label: 'Ist' },
  { key: 'saldo', label: 'Saldo' },
];

/**
 * What a click in the sheet fills in. "day1" = the cell with day 1 (row with the days + column of day 1),
 * "firstName" = the first person's name (name column + first person row), "secondName" = the next person's
 * name (rows per person = the distance; without it the app guesses standard layout blocks and may take a one-row
 * person as part of the one above), a value = its column and row.
 */
export type Target =
  | 'day1'
  | 'firstName'
  | 'secondName'
  | 'weekdayRow'
  | 'lastPersonRow'
  | 'firstNameColumn'
  | ValueKey;

export const TARGETS: { target: Target; label: string }[] = [
  { target: 'day1', label: 'Tag 1 (die Zelle mit der 1)' },
  { target: 'firstName', label: 'Name der ersten Person' },
  { target: 'secondName', label: 'Name der zweiten Person' },
  { target: 'weekdayRow', label: 'Wochentag von Tag 1 (Mo, Di, …)' },
  { target: 'contract', label: 'Vertrag der ersten Person' },
  { target: 'title', label: 'Titel der ersten Person' },
  { target: 'soll', label: 'Soll der ersten Person' },
  { target: 'saldoVm', label: 'Saldo VM der ersten Person' },
  { target: 'ist', label: 'Ist der ersten Person' },
  { target: 'saldo', label: 'Saldo der ersten Person' },
  { target: 'lastPersonRow', label: 'Letzte Zeile der letzten Person' },
  { target: 'firstNameColumn', label: 'Vorname der ersten Person (nur bei eigener Spalte)' },
];

/** Targets the "next" step never jumps to by itself (rarely needed). */
const OPTIONAL_TARGETS: Target[] = ['lastPersonRow', 'firstNameColumn'];

const PLAIN_KEYS = PLAIN_FIELDS.map((f) => f.key);
const VALUE_KEYS = VALUE_FIELDS.map((f) => f.key);

/** "A" -> 0, "af" -> 31; -1 if it is no column. */
export function columnIndex(column: string): number {
  const c = column.trim().toUpperCase();
  if (!/^[A-Z]{1,3}$/.test(c)) return -1;
  let n = 0;
  for (const ch of c) n = n * 26 + (ch.charCodeAt(0) - 64);
  return n - 1;
}

/** 0 -> "A", 27 -> "AB". */
export function columnLetter(index: number): string {
  let n = index + 1;
  let s = '';
  while (n > 0) {
    const r = (n - 1) % 26;
    s = String.fromCharCode(65 + r) + s;
    n = Math.floor((n - 1) / 26);
  }
  return s;
}

const text = (n: number | string | null | undefined) =>
  n === null || n === undefined ? '' : String(n);

/** The form for a layout (the app's, or none = empty) on this sheet. */
export function draftFrom(layout: Layout | null, sheet: string | null): LayoutDraft {
  const plain = Object.fromEntries(PLAIN_KEYS.map((k) => [k, ''])) as Record<PlainKey, string>;
  const values = Object.fromEntries(VALUE_KEYS.map((k) => [k, { column: '', row: '' }])) as Record<
    ValueKey,
    { column: string; row: string }
  >;
  if (layout) {
    for (const k of PLAIN_KEYS) plain[k] = text(layout[k]);
    for (const k of VALUE_KEYS) {
      const f = layout[k];
      if (f) values[k] = { column: f.column, row: text(f.row) };
    }
  }
  return { sheet: layout?.sheet ?? sheet, plain, values };
}

const ROW = /^\d{1,7}$/;

/**
 * The checks the form can do itself, keyed like the backend's 400 fields ("layout.nameColumn",
 * "layout.contract.row"); the backend checks the rest (order of the rows, …) and answers the same way.
 */
export function validateLayout(d: LayoutDraft): Record<string, string> {
  const e: Record<string, string> = {};
  for (const f of PLAIN_FIELDS) {
    const v = d.plain[f.key].trim();
    const k = `layout.${f.key}`;
    if (!v) {
      if (f.required) e[k] = 'Bitte angeben';
    } else if (f.kind === 'column') {
      if (columnIndex(v) < 0) e[k] = 'Eine Spalte wie A, B oder AF';
    } else if (!ROW.test(v) || Number(v) < 1) {
      e[k] = 'Eine Zeilennummer wie 4';
    } else if (f.kind === 'count' && Number(v) > MAX_ROWS_PER_PERSON) {
      e[k] = `1 bis ${MAX_ROWS_PER_PERSON}`;
    }
  }
  const firstName = d.plain.firstNameColumn.trim();
  if (firstName && !e['layout.firstNameColumn']) {
    const c = columnIndex(firstName);
    if (c === columnIndex(d.plain.nameColumn)) {
      e['layout.firstNameColumn'] = 'Eine andere Spalte als die Namen (Nachname)';
    } else if (c === columnIndex(d.plain.firstDayColumn)) {
      e['layout.firstNameColumn'] = 'Eine andere Spalte als Tag 1';
    }
  }
  const perPerson = Number(d.plain.rowsPerPerson.trim()) || MAX_ROWS_PER_PERSON;
  for (const f of VALUE_FIELDS) {
    const { column, row } = d.values[f.key];
    const k = `layout.${f.key}`;
    if (!column.trim() && !row.trim()) continue;
    if (!column.trim()) e[`${k}.column`] = 'Spalte fehlt';
    else if (columnIndex(column) < 0) e[`${k}.column`] = 'Eine Spalte wie A, B oder AF';
    if (!row.trim()) {
      if (f.key !== 'contract') e[`${k}.row`] = 'Zeile fehlt (1 = Zeile mit dem Namen)';
    } else if (!ROW.test(row.trim()) || Number(row) < 1 || Number(row) > perPerson) {
      e[`${k}.row`] = `1 bis ${perPerson} (1 = Zeile mit dem Namen)`;
    }
  }
  return e;
}

/** What is sent as part "layout". Call only when validateLayout is empty. */
export function toLayout(d: LayoutDraft): Layout {
  const num = (v: string) => (v.trim() ? Number(v.trim()) : null);
  const col = (v: string) => (v.trim() ? v.trim().toUpperCase() : null);
  const field = (k: ValueKey): LayoutField | null => {
    const v = d.values[k];
    const column = col(v.column);
    return column ? { column, row: num(v.row) } : null;
  };
  return {
    sheet: d.sheet,
    dayHeaderRow: num(d.plain.dayHeaderRow),
    firstDayColumn: col(d.plain.firstDayColumn),
    weekdayRow: num(d.plain.weekdayRow),
    nameColumn: col(d.plain.nameColumn),
    // only when set: a layout without it goes back unchanged (as the backend saves it)
    ...(col(d.plain.firstNameColumn) ? { firstNameColumn: col(d.plain.firstNameColumn) } : {}),
    firstPersonRow: num(d.plain.firstPersonRow),
    lastPersonRow: num(d.plain.lastPersonRow),
    rowsPerPerson: num(d.plain.rowsPerPerson),
    title: field('title'),
    contract: field('contract'),
    soll: field('soll'),
    saldoVm: field('saldoVm'),
    ist: field('ist'),
    saldo: field('saldo'),
  };
}

/** Is everything a click on this target fills in still empty? */
function isEmpty(d: LayoutDraft, t: Target): boolean {
  switch (t) {
    case 'day1':
      return !d.plain.dayHeaderRow.trim() || !d.plain.firstDayColumn.trim();
    case 'firstName':
      return !d.plain.nameColumn.trim() || !d.plain.firstPersonRow.trim();
    case 'secondName':
      return !d.plain.rowsPerPerson.trim();
    case 'weekdayRow':
    case 'lastPersonRow':
    case 'firstNameColumn':
      return !d.plain[t].trim();
    default:
      return !d.values[t].column.trim();
  }
}

/**
 * The PDL clicked the cell (row, column: 0-based) for the target. A value's row is counted from the first
 * person's name row (1 = name row), within one person when "rows per person" is set.
 */
export function fillFromCell(d: LayoutDraft, t: Target, row: number, column: number): LayoutDraft {
  const r = String(row + 1);
  const c = columnLetter(column);
  switch (t) {
    case 'day1':
      return { ...d, plain: { ...d.plain, dayHeaderRow: r, firstDayColumn: c } };
    case 'firstName':
      return { ...d, plain: { ...d.plain, nameColumn: c, firstPersonRow: r } };
    case 'secondName': {
      const rows = row + 1 - Number(d.plain.firstPersonRow);
      if (!(rows >= 1 && rows <= MAX_ROWS_PER_PERSON)) return d;
      return { ...d, plain: { ...d.plain, rowsPerPerson: String(rows) } };
    }
    case 'weekdayRow':
    case 'lastPersonRow':
      return { ...d, plain: { ...d.plain, [t]: r } };
    case 'firstNameColumn':
      return { ...d, plain: { ...d.plain, firstNameColumn: c } };
    default: {
      const first = Number(d.plain.firstPersonRow) - 1;
      const perPerson = Number(d.plain.rowsPerPerson) || 0;
      let relative = '';
      if (Number.isInteger(first) && first >= 0 && row >= first) {
        const offset = perPerson ? (row - first) % perPerson : row - first;
        if (offset < MAX_ROWS_PER_PERSON) relative = String(offset + 1);
      }
      return { ...d, values: { ...d.values, [t]: { column: c, row: relative } } };
    }
  }
}

/** The next target after this one whose fields are still empty, or null. Required ones (day 1, name) first. */
export function nextTarget(d: LayoutDraft, after: Target | null): Target | null {
  const order = TARGETS.map((t) => t.target);
  for (const t of ['day1', 'firstName'] as Target[]) if (isEmpty(d, t)) return t;
  const start = after ? order.indexOf(after) + 1 : 0;
  for (const t of order.slice(start)) if (isEmpty(d, t) && !OPTIONAL_TARGETS.includes(t)) return t;
  return null;
}

/** What a cell of the sheet is, for colouring it: day header, weekdays, names, a value of a person. */
export type CellRole = 'days' | 'weekdays' | 'names' | 'value' | 'day1' | 'firstName';

/** Roles of the cells the layout points at, keyed "row:column" (0-based). Only cells that have one. */
export function cellRoles(d: LayoutDraft, rows: number, columns: number): Map<string, CellRole> {
  const roles = new Map<string, CellRole>();
  const row = (v: string) => (ROW.test(v.trim()) ? Number(v.trim()) - 1 : -1);
  const dayRow = row(d.plain.dayHeaderRow);
  const dayCol = columnIndex(d.plain.firstDayColumn);
  const weekdayRow = row(d.plain.weekdayRow);
  const nameCol = columnIndex(d.plain.nameColumn);
  const firstNameCol = columnIndex(d.plain.firstNameColumn);
  const first = row(d.plain.firstPersonRow);
  const lastRow = row(d.plain.lastPersonRow);
  const last = lastRow >= 0 ? Math.min(lastRow, rows - 1) : rows - 1;
  const perPerson = Number(d.plain.rowsPerPerson) || 0;

  if (dayRow >= 0 && dayCol >= 0) {
    for (let c = dayCol; c < columns; c++) roles.set(`${dayRow}:${c}`, 'days');
    roles.set(`${dayRow}:${dayCol}`, 'day1');
  }
  if (weekdayRow >= 0 && dayCol >= 0) {
    for (let c = dayCol; c < columns; c++) roles.set(`${weekdayRow}:${c}`, 'weekdays');
  }
  if (first >= 0 && nameCol >= 0) {
    const step = perPerson || 1;
    for (let r = first; r <= last; r += step) {
      roles.set(`${r}:${nameCol}`, 'names');
      if (firstNameCol >= 0) roles.set(`${r}:${firstNameCol}`, 'names');
    }
    roles.set(`${first}:${nameCol}`, 'firstName');
  }
  if (first >= 0) {
    for (const f of VALUE_FIELDS) {
      const v = d.values[f.key];
      const c = columnIndex(v.column);
      if (c < 0) continue;
      const offset = ROW.test(v.row.trim()) ? Number(v.row.trim()) - 1 : 0;
      if (perPerson) {
        for (let r = first + offset; r <= last; r += perPerson) roles.set(`${r}:${c}`, 'value');
      } else {
        roles.set(`${first + offset}:${c}`, 'value');
      }
    }
  }
  return roles;
}

/** The field a value cell belongs to ("Vertrag") for the cell's tooltip, keyed like cellRoles. */
export function valueLabels(d: LayoutDraft): Map<string, string> {
  const labels = new Map<string, string>();
  const first = Number(d.plain.firstPersonRow) - 1;
  if (!(first >= 0)) return labels;
  for (const f of VALUE_FIELDS) {
    const v = d.values[f.key];
    const c = columnIndex(v.column);
    if (c < 0) continue;
    const offset = Number(v.row) > 0 ? Number(v.row) - 1 : 0;
    labels.set(`${first + offset}:${c}`, f.label);
  }
  return labels;
}
