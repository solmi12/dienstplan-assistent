import { GROUP_LABELS, StaffGroup } from '../employees/employee';
import { hours } from '../import/import-preview';
import { GridCell, GridRow } from '../plan/month-grid-model';
import { ShiftCategory } from '../shiftcodes/shift-code';

/** One imported month (GET /api/schedules, newest first). */
export interface ScheduleSummary {
  scheduleId: string;
  month: string;
  status: string;
  createdAt: string;
  people: number;
  entries: number;
}

/** CHOSEN = imported (or the plan in use); PLANNING = opened in the app for planning, no import yet. */
export type ScheduleStatus = 'CHOSEN' | 'PLANNING';

/**
 * A saved month (GET /api/schedules/{month}). A PLANNING month lists all active employees, also those
 * without entries (balance null).
 */
export interface Schedule {
  scheduleId: string;
  month: string;
  status: ScheduleStatus;
  days: string[];
  /** sorted by name */
  people: SchedulePerson[];
}

export interface SchedulePerson {
  employeeId: string;
  name: string;
  group: StaffGroup | null;
  homeStationCode: string | null;
  active: boolean;
  /** "Aktiv ab"; days before cannot be planned */
  activeFrom: string;
  /** "Aktiv bis", null = open; days after cannot be planned */
  activeUntil: string | null;
  /** numbers as read from the export, or calculated by the app (calculated = true); null = unknown */
  balance: {
    soll: number | null;
    saldoVm: number | null;
    ist: number | null;
    saldo: number | null;
    /** true = worked out by the app (confirmed Soll formula, Saldo of the month before), not read from a file */
    calculated?: boolean;
  } | null;
  /** days without an entry have none */
  entries: ScheduleEntry[];
}

export interface ScheduleEntry {
  assignmentId: string;
  date: string;
  shiftCodeId: string;
  code: string;
  label: string;
  category: ShiftCategory;
  start: string | null;
  end: string | null;
  start2: string | null;
  end2: string | null;
  /** paid hours as in the legend, e.g. "7.00" */
  hours: string | null;
  stationCode: string | null;
  /** fixed entry (Urlaub, Schule, …): never changed by the planner */
  locked: boolean;
  /** announced, not live yet: a mark like FW read from the rows below, shown small next to the main code */
  fromMark?: boolean;
}

/** Shifts a replacement can be found for: the care shifts. Absences, Verwaltung, marks are not. */
const CARE: ShiftCategory[] = ['FRUEH', 'SPAET', 'NACHT', 'GETEILT'];

export function isCareShift(entry: Pick<ScheduleEntry, 'category'>): boolean {
  return CARE.includes(entry.category);
}

/**
 * The cell of one day: the main code (first entry that is not a mark) with its station, plus the
 * marks (FW, …) small below. Several entries on a day are all shown, nothing is dropped.
 */
export function cellOf(entries: ScheduleEntry[], canPick: boolean): GridCell {
  const main = entries.filter((e) => !e.fromMark);
  const marks = entries.filter((e) => e.fromMark).map((e) => e.code);
  const first = main[0] ?? null;
  return {
    code: main.map((e) => e.code).join(' ') || null,
    marks: [
      ...new Set([...main.map((e) => e.stationCode).filter((s): s is string => !!s), ...marks]),
    ],
    selectable: canPick && !!first && isCareShift(first),
    locked: main.some((e) => e.locked) || undefined,
  };
}

/**
 * The month as grid rows. `station` = only people with that home station or a shift there.
 * `stationColumn`: the home station goes to its own column (GridRow.station), not into the grey line.
 */
export function scheduleRows(
  schedule: Schedule,
  canPick: boolean,
  station: string | null = null,
  stationColumn = false,
): GridRow[] {
  return schedule.people
    .filter(
      (p) =>
        !station ||
        p.homeStationCode === station ||
        p.entries.some((e) => e.stationCode === station),
    )
    .map((p): GridRow => {
      const byDate = new Map<string, ScheduleEntry[]>();
      for (const e of p.entries) byDate.set(e.date, [...(byDate.get(e.date) ?? []), e]);
      const b = p.balance;
      return {
        id: p.employeeId,
        name: p.name,
        badge: p.group ? undefined : { label: 'Gruppe fehlt', setup: true },
        sub: [
          p.group ? GROUP_LABELS[p.group] : '',
          stationColumn ? '' : (p.homeStationCode ?? ''),
          p.active ? '' : 'inaktiv',
        ]
          .filter(Boolean)
          .join(' · '),
        cells: new Map([...byDate.entries()].map(([date, es]) => [date, cellOf(es, canPick)])),
        extra: [num(b?.soll), num(b?.saldoVm), num(b?.ist), num(b?.saldo)],
        extraCalculated: !!b?.calculated,
        station: p.homeStationCode,
        active: p.activeFrom ? { from: p.activeFrom, until: p.activeUntil ?? null } : undefined,
      };
    });
}

function num(v: number | string | null | undefined): string {
  return v === null || v === undefined || v === '' ? '' : hours(Number(v));
}

/** Stations that appear in the month (home stations and shift stations), sorted. */
export function stationsOf(schedule: Schedule): string[] {
  const set = new Set<string>();
  for (const p of schedule.people) {
    if (p.homeStationCode) set.add(p.homeStationCode);
    for (const e of p.entries) if (e.stationCode) set.add(e.stationCode);
  }
  return [...set].sort();
}

/** The person and entries of a picked cell. */
export function entriesAt(schedule: Schedule, employeeId: string, date: string) {
  const person = schedule.people.find((p) => p.employeeId === employeeId) ?? null;
  return { person, entries: person?.entries.filter((e) => e.date === date) ?? [] };
}

/** "06:15–13:45", with the second part of a split shift. */
export function timesOf(e: Pick<ScheduleEntry, 'start' | 'end' | 'start2' | 'end2'>): string {
  const range = (a: string | null, b: string | null) =>
    a && b ? `${a.slice(0, 5)}–${b.slice(0, 5)}` : '';
  return [range(e.start, e.end), range(e.start2, e.end2)].filter(Boolean).join(' und ');
}
