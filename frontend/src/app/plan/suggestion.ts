import { GROUP_LABELS, StaffGroup } from '../employees/employee';
import { RuleCheckResult } from '../rulecheck/violations';
import { Schedule, ScheduleEntry } from '../schedule/schedule';
import { GridRow, shortDate } from './month-grid-model';

/** A shift the planner places (backend "generated" entry: the plan's entry shape plus the employee). */
export interface GeneratedEntry extends ScheduleEntry {
  employeeId: string;
  /** always "SOLVER" */
  source: string;
}

/** A place the planner could not fill without breaking a hard rule. */
export interface OpenSlot {
  date: string;
  /** null = a whole-home requirement line */
  buildingId: string | null;
  stationCode: string | null;
  /** FRUEH, SPAET, NACHT, GETEILT */
  shift: string;
  /** FACHKRAFT or HELFER (who is missing) */
  group: StaffGroup;
}

/**
 * POST /api/schedules/{month}/generate (M6 step 1): one suggestion, stored as status SUGGESTION (a new
 * one replaces it). The PDL's entries are not in it: the grid shows them from the plan as they are.
 */
export interface Suggestion {
  suggestionId: string;
  month: string;
  status: 'SUGGESTION';
  /** hard = real hard errors, ask = questions to confirm ("kann nur" not confirmed, "Gruppe fehlt"), soft */
  score: { hard: number; ask: number; soft: number };
  generated: GeneratedEntry[];
  openSlots: OpenSlot[];
  ruleCheck: RuleCheckResult;
}

/** The month with the suggestion's shifts added to the people's entries (the plan's own entries stay). */
export function withSuggestion(schedule: Schedule, suggestion: Suggestion): Schedule {
  const byPerson = new Map<string, ScheduleEntry[]>();
  for (const g of suggestion.generated) {
    byPerson.set(g.employeeId, [...(byPerson.get(g.employeeId) ?? []), g]);
  }
  return {
    ...schedule,
    people: schedule.people.map((p) => {
      const added = byPerson.get(p.employeeId);
      return added ? { ...p, entries: [...p.entries, ...added] } : p;
    }),
  };
}

/** Cells that hold a shift of the suggestion get the "Vom Vorschlag" look. */
export function markSuggested(rows: GridRow[], suggestion: Suggestion): GridRow[] {
  const days = new Map<string, Set<string>>();
  for (const g of suggestion.generated) {
    days.set(g.employeeId, (days.get(g.employeeId) ?? new Set()).add(g.date));
  }
  return rows.map((r) => {
    const mine = days.get(r.id);
    if (!mine) return r;
    const cells = new Map(r.cells);
    for (const date of mine) {
      const cell = cells.get(date);
      if (cell) cells.set(date, { ...cell, tone: 'suggested' });
    }
    return { ...r, cells };
  });
}

const SHIFTS: Record<string, string> = {
  FRUEH: 'Früh',
  SPAET: 'Spät',
  NACHT: 'Nacht',
  GETEILT: 'Geteilt',
};

/** "Do 12.03. Früh, Fachkraft (AB)"; no station = a whole-home line. */
export function openSlotText(slot: OpenSlot): string {
  const station = slot.stationCode ? ` (${slot.stationCode})` : '';
  const group = GROUP_LABELS[slot.group] ?? slot.group;
  return `${shortDate(slot.date)} ${SHIFTS[slot.shift] ?? slot.shift}, ${group}${station}`;
}

/** "2 harte Verstöße · 3 zu bestätigen · 4 weiche"; parts that are 0 are left out, except the hard one. */
export function scoreText(score: { hard: number; ask?: number; soft: number }): string {
  const parts = [
    score.hard === 0
      ? 'keine harten Verstöße'
      : `${score.hard} ${score.hard === 1 ? 'harter Verstoß' : 'harte Verstöße'}`,
  ];
  if (score.ask) parts.push(`${score.ask} zu bestätigen`);
  if (score.soft) parts.push(`${score.soft} ${score.soft === 1 ? 'weicher' : 'weiche'}`);
  return parts.join(' · ');
}
