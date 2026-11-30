import { Building } from '../employees/employee';
import { Violation, countKinds, isAsk } from '../rulecheck/violations';
import { Schedule } from '../schedule/schedule';
import { CellProblem, GridDay, GridRow } from './month-grid-model';

/** POST /api/rule-check (backend RuleCheckRequest): every day from `from` to `to` is checked. */
export interface RuleCheckRequest {
  from: string;
  to: string;
  assignments: {
    employeeId: string;
    date: string;
    shiftCodeId: string;
    /** where the person works (counts for that station's staffing); null = none (Urlaub, …) */
    buildingId: string | null;
  }[];
}

/**
 * The saved month as a rule-check request: the whole month, every saved entry. The station code of an
 * entry ("AB") is turned into the station's id; an unknown code is sent as no station.
 */
export function checkRequest(schedule: Schedule, buildings: Building[]): RuleCheckRequest {
  const idOf = new Map(buildings.map((b) => [b.code.toLowerCase(), b.id]));
  const [y, m] = schedule.month.split('-').map(Number);
  const last = new Date(Date.UTC(y, m, 0)).getUTCDate();
  return {
    from: `${schedule.month}-01`,
    to: `${schedule.month}-${String(last).padStart(2, '0')}`,
    assignments: schedule.people.flatMap((p) =>
      p.entries.map((e) => ({
        employeeId: p.employeeId,
        date: e.date,
        shiftCodeId: e.shiftCodeId,
        buildingId: e.stationCode ? (idOf.get(e.stationCode.toLowerCase()) ?? null) : null,
      })),
    ),
  };
}

/**
 * All violations of one place as one problem: HARD if any is a real hard error, else ASK if any is a
 * question to confirm, else SOFT; every message (+ hint) once.
 */
export function problemOf(violations: Violation[]): CellProblem | undefined {
  if (violations.length === 0) return undefined;
  const texts = [
    ...new Set(violations.map((v) => (v.hint ? `${v.message} – ${v.hint}` : v.message))),
  ];
  return {
    strength: violations.some((v) => v.strength === 'HARD' && !isAsk(v))
      ? 'HARD'
      : violations.some(isAsk)
        ? 'ASK'
        : 'SOFT',
    text: texts.join(' · '),
  };
}

/**
 * Puts the violations on the grid: a person's violation on that person's cell of the day (an empty
 * cell gets one, so nothing is lost); a violation without a person (e.g. staffing of a shift) on the
 * day head. Rows and days are copied, the inputs stay unchanged.
 */
export function markViolations(
  rows: GridRow[],
  days: GridDay[],
  violations: Violation[],
): { rows: GridRow[]; days: GridDay[] } {
  const byCell = new Map<string, Violation[]>();
  const byDay = new Map<string, Violation[]>();
  for (const v of violations) {
    if (v.employeeId) {
      const key = `${v.employeeId}|${v.date}`;
      byCell.set(key, [...(byCell.get(key) ?? []), v]);
    } else {
      byDay.set(v.date, [...(byDay.get(v.date) ?? []), v]);
    }
  }
  return {
    days: days.map((d) => {
      const problem = problemOf(byDay.get(d.date) ?? []);
      return problem ? { ...d, problem } : d;
    }),
    rows: rows.map((r) => {
      const cells = new Map(r.cells);
      for (const d of days) {
        const problem = problemOf(byCell.get(`${r.id}|${d.date}`) ?? []);
        if (problem)
          cells.set(d.date, { ...(cells.get(d.date) ?? { code: null, marks: [] }), problem });
      }
      return { ...r, cells };
    }),
  };
}

/**
 * "5 Verstöße: 2 hart, 3 weich", "1 Verstoß: 1 hart", "Keine Verstöße – …"; questions to confirm
 * are named apart: "2 Verstöße: 2 weich · 3 zu bestätigen", "Keine Verstöße · 1 zu bestätigen".
 */
export function countText(hard: number, soft: number, ask = 0): string {
  const total = hard + soft;
  const questions = ask ? `${ask} zu bestätigen` : '';
  if (total === 0) {
    return questions
      ? `Keine Verstöße · ${questions}`
      : 'Keine Verstöße – der Plan hält alle aktiven Regeln ein.';
  }
  const parts = [hard ? `${hard} hart` : '', soft ? `${soft} weich` : ''].filter(Boolean);
  const text = `${total} ${total === 1 ? 'Verstoß' : 'Verstöße'}: ${parts.join(', ')}`;
  return questions ? `${text} · ${questions}` : text;
}

/** countText of a rule-check result, the questions apart from the real hard errors. */
export function resultText(violations: Violation[]): string {
  const k = countKinds(violations);
  return countText(k.hard, k.soft, k.ask);
}
