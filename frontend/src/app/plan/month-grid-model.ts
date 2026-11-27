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
  strength: 'HARD' | 'SOFT';
  text: string;
}

export interface GridCell {
  /** shift code as written, or null for an empty cell */
  code: string | null;
  /** station (AB/NB) or mark (FW) shown under the code */
  marks: string[];
  /** a note on this cell (open question, problem); shown as tooltip and dashed outline */
  flag?: string;
  /** the PDL can click it (e.g. a care shift for "Ersatz finden") */
  selectable?: boolean;
  /** extra look: the person is away (marked abwesend), or the cell was filled as a replacement */
  tone?: 'absent' | 'replacement';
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
