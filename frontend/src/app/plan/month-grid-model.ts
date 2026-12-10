/**
 * Display model of the month grid (people × days), independent of where the data comes from
 * (import preview, saved month, later the plan view). A small mapper turns each source into this.
 */

export interface GridDay {
  /** "2026-12-01" */
  date: string;
  day: number;
  /** "Mo" … "So" */
  weekday: string;
  weekend: boolean;
  holiday: boolean;
  /** a broken rule of the whole day / shift (e.g. staffing), shown on the day head */
  problem?: CellProblem;
}

/** Broken rules on a cell or day: HARD = red, SOFT = amber; text = all messages of that place. */
export interface CellProblem {
  /** ASK = only questions to confirm ("Gruppe fehlt", "kann nur" not confirmed), not a real error */
  strength: 'HARD' | 'ASK' | 'SOFT';
  text: string;
}

export interface GridCell {
  /** shift code as written, or null for an empty cell */
  code: string | null;
  /** station (AB/NB) or mark (FW) shown under the code */
  marks: string[];
  /** a note on this cell (open question, problem); shown as tooltip and dashed outline */
  flag?: string;
  /** a plain tooltip without any mark (e.g. a suggested shift against the person's wishes) */
  hint?: string;
  /** the PDL can click it (e.g. a care shift for "Ersatz finden") */
  selectable?: boolean;
  /** extra look: the person is away (marked abwesend), filled as a replacement, or from a plan suggestion */
  tone?: 'absent' | 'replacement' | 'suggested';
  /** fill colour "RRGGBB" of a cell that has only a colour (import preview), else unset */
  colour?: string | null;
  /** fixed entry (Urlaub, Schule, …): never changed by the planner; marked in the corner */
  locked?: boolean;
  /** broken rules of this person on this day (rule check) */
  problem?: CellProblem;
}

export interface GridRow {
  /** stable key: employee id, or the file row for an import */
  id: string;
  name: string;
  /** small chip after the name, e.g. "neu" (setup = dashed, needs the PDL) */
  badge?: { label: string; setup: boolean };
  /** second line: title, contract, … */
  sub?: string;
  /** by date ("2026-12-01") */
  cells: Map<string, GridCell>;
  /** values for the extra columns at the end, in their order */
  extra?: string[];
  /** the extra values were calculated by the app (shown in italics, "berechnet" on hover) */
  extraCalculated?: boolean;
  /** Home station code for the station column ("AB"); null = none. Only shown with `stationColumn`. */
  station?: string | null;
  /** "Aktiv ab / bis": days outside are greyed out and cannot be selected. Missing = every day. */
  active?: ActiveRange;
}

/** A station the PDL can pick in the station column. */
export interface StationChoice {
  id: string;
  code: string;
  name: string;
}

/** The PDL picked a home station for a row (null = "keine Stammstation"). */
export interface StationPick {
  rowId: string;
  buildingId: string | null;
}

/** A person's active days: from (always) and until (null = open), "YYYY-MM-DD". */
export interface ActiveRange {
  from: string;
  until: string | null;
}

/** The day is outside the person's active days. */
export function isOutside(range: ActiveRange | undefined, date: string): boolean {
  return !!range && (date < range.from || (!!range.until && date > range.until));
}

/** "Nicht aktiv (aktiv ab 01.02.2027)" / "(aktiv bis 31.03.2027)" for a day outside. */
export function outsideText(range: ActiveRange, date: string): string {
  const de = (iso: string) => `${iso.slice(8, 10)}.${iso.slice(5, 7)}.${iso.slice(0, 4)}`;
  return date < range.from
    ? `Nicht aktiv (aktiv ab ${de(range.from)})`
    : `Nicht aktiv (aktiv bis ${de(range.until!)})`;
}

/** A cell the PDL picked. */
export interface GridPick {
  rowId: string;
  date: string;
}

const WEEKDAYS = ['So', 'Mo', 'Di', 'Mi', 'Do', 'Fr', 'Sa'];

export function gridDay(date: string, holidays: string[]): GridDay {
  const d = new Date(date + 'T00:00:00Z');
  const wd = d.getUTCDay();
  return {
    date,
    day: d.getUTCDate(),
    weekday: WEEKDAYS[wd],
    weekend: wd === 0 || wd === 6,
    holiday: holidays.includes(date),
  };
}

/** Every day of a month ("2026-12") as columns. */
export function monthDays(month: string, holidays: string[]): GridDay[] {
  const [y, m] = month.split('-').map(Number);
  const count = new Date(Date.UTC(y, m, 0)).getUTCDate();
  return Array.from({ length: count }, (_, i) =>
    gridDay(`${month}-${String(i + 1).padStart(2, '0')}`, holidays),
  );
}

/** "Do 18.12." for a date. */
export function shortDate(date: string): string {
  const d = gridDay(date, []);
  return `${d.weekday} ${d.day}.${date.slice(5, 7)}.`;
}

/**
 * Days selected in the grid's selection mode: always days of ONE person (row). `anchor` = the day last
 * clicked without Shift, where a Shift range starts. Dates sorted.
 */
export interface GridSelection {
  rowId: string;
  dates: string[];
  anchor: string;
}

/** Click (or Enter/Space): toggles the day; a day of another person starts a new selection. null = empty. */
export function toggleDay(
  sel: GridSelection | null,
  rowId: string,
  date: string,
): GridSelection | null {
  if (!sel || sel.rowId !== rowId) return { rowId, dates: [date], anchor: date };
  const dates = sel.dates.includes(date)
    ? sel.dates.filter((d) => d !== date)
    : [...sel.dates, date].sort();
  return dates.length ? { rowId, dates, anchor: date } : null;
}

/**
 * Shift+click (or Shift+Enter/Space, Shift+arrow): adds every day from the anchor to `date` (in the
 * order of `days`). Without a selection of this person it selects only `date`. The anchor stays.
 */
export function rangeTo(
  sel: GridSelection | null,
  rowId: string,
  date: string,
  days: Pick<GridDay, 'date'>[],
): GridSelection {
  if (!sel || sel.rowId !== rowId) return { rowId, dates: [date], anchor: date };
  const order = days.map((d) => d.date);
  const a = order.indexOf(sel.anchor);
  const b = order.indexOf(date);
  if (a < 0 || b < 0) return { ...sel, dates: [...new Set([...sel.dates, date])].sort() };
  const range = order.slice(Math.min(a, b), Math.max(a, b) + 1);
  return { ...sel, dates: [...new Set([...sel.dates, ...range])].sort() };
}
