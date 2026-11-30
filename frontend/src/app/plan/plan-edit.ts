import { fieldErrors } from '../employees/employee-api';
import { Building, Employee } from '../employees/employee';
import { Schedule, SchedulePerson, ScheduleSummary } from '../schedule/schedule';
import { CATEGORIES, ShiftCode } from '../shiftcodes/shift-code';
import { errorMessage } from '../shiftcodes/shift-code-api';
import { MonthMark } from './month-picker';

/** PUT /api/schedules/{month}/entries: one code (or none = clear) on days of one person. */
export interface EntriesRequest {
  employeeId: string;
  /** 1–31 days */
  dates: string[];
  /** null = clear the days */
  shiftCodeId: string | null;
  /** null = the person's home station for care shifts, none for other codes */
  buildingId: string | null;
}

/** Codes the PDL sets most in a future month: first in the picker (user decision: Urlaub and Wunschfrei). */
const FIRST = ['UR', 'WF'];
const CARE = ['FRUEH', 'SPAET', 'NACHT', 'GETEILT'];

/** Active codes for the picker: UR and WF first, then the legend order (category, then code). */
export function orderCodes(codes: ShiftCode[]): ShiftCode[] {
  const cat = (c: ShiftCode) => CATEGORIES.findIndex((k) => k.key === c.category);
  const first = (c: ShiftCode) => {
    const i = FIRST.indexOf(c.code.toUpperCase());
    return i < 0 ? FIRST.length : i;
  };
  return codes
    .filter((c) => c.active)
    .sort((a, b) => first(a) - first(b) || cat(a) - cat(b) || a.code.localeCompare(b.code, 'de'));
}

/** A care shift may get a station; other codes (Urlaub, WF, …) have none. */
export function needsStation(code: Pick<ShiftCode, 'category'> | null | undefined): boolean {
  return !!code && CARE.includes(code.category);
}

/** Errors of a failed save: per selected day ("dates[i]") and for the bar (person, code, station, other). */
export interface EditErrors {
  days: Record<string, string>;
  general: string[];
}

export function editErrors(error: unknown, sentDates: string[]): EditErrors {
  const out: EditErrors = { days: {}, general: [] };
  const fields = fieldErrors(error);
  for (const { field, message } of fields) {
    const m = /^dates\[(\d+)\]$/.exec(field);
    const day = m ? sentDates[Number(m[1])] : undefined;
    if (day) out.days[day] ??= message;
    else if (!out.general.includes(message)) out.general.push(message);
  }
  if (fields.length === 0) out.general.push(errorMessage(error));
  return out;
}

/** The month with one person's row replaced by the saved one (or added, if not there yet). */
export function replacePerson(schedule: Schedule, person: SchedulePerson): Schedule {
  const found = schedule.people.some((p) => p.employeeId === person.employeeId);
  return {
    ...schedule,
    people: found
      ? schedule.people.map((p) => (p.employeeId === person.employeeId ? person : p))
      : [...schedule.people, person].sort((a, b) => a.name.localeCompare(b.name, 'de')),
  };
}

/** Picker marks: which months already have a plan (imported or in planning). */
export function monthMarks(
  summaries: Pick<ScheduleSummary, 'month' | 'status'>[],
): Record<string, MonthMark> {
  const marks: Record<string, MonthMark> = {};
  for (const m of summaries) marks[m.month] = m.status === 'PLANNING' ? 'PLANNING' : 'CHOSEN';
  return marks;
}

/**
 * The planning view of a month that has no plan yet: the employees whose "Aktiv ab / bis" overlaps the
 * month (as GET /api/employees?month= returns them), no entries, no balance. The plan itself is created
 * on the first "Eintragen" (POST /api/schedules).
 */
export function emptyPlan(month: string, employees: Employee[], buildings: Building[]): Schedule {
  const codeOf = new Map(buildings.map((b) => [b.id, b.code]));
  return {
    scheduleId: '',
    month,
    status: 'PLANNING',
    days: [],
    people: employees
      .map((e) => ({
        employeeId: e.id,
        name: e.name,
        group: e.group,
        homeStationCode: e.homeBuildingId ? (codeOf.get(e.homeBuildingId) ?? null) : null,
        active: e.active,
        activeFrom: e.activeFrom,
        activeUntil: e.activeUntil,
        balance: null,
        entries: [],
      }))
      .sort((a, b) => a.name.localeCompare(b.name, 'de')),
  };
}

/** Name search: every typed word must be in the name; case, umlauts and accents do not matter. */
export function matchesName(name: string, query: string): boolean {
  const norm = (s: string) =>
    s
      .toLowerCase()
      .replace(/ä/g, 'ae')
      .replace(/ö/g, 'oe')
      .replace(/ü/g, 'ue')
      .replace(/ß/g, 'ss')
      .normalize('NFD')
      .replace(/[̀-ͯ]/g, '');
  const n = norm(name);
  return norm(query)
    .split(/[\s,]+/)
    .filter(Boolean)
    .every((w) => n.includes(w));
}
