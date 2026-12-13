import { GROUP_LABELS, StaffGroup } from '../employees/employee';
import { RuleCheckResult } from '../rulecheck/violations';
import { Schedule, ScheduleEntry } from '../schedule/schedule';
import { GridRow, shortDate } from './month-grid-model';

/** A shift the planner places (backend "generated" entry: the plan's entry shape plus the employee). */
export interface GeneratedEntry extends ScheduleEntry {
  employeeId: string;
  /** always "SOLVER" */
  source: string;
  /** the shift kind is not one of the person's confirmed "lieber" (hint only) */
  againstLikes?: boolean;
  /** not on the person's home station (hint only) */
  otherStation?: boolean;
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

/** One of up to three suggestions of a "generate" answer; variant 1 = the best. */
export interface SuggestionVariant {
  variant: number;
  suggestionId: string;
  score: { hard: number; ask: number; soft: number };
  generated: GeneratedEntry[];
  openSlots: OpenSlot[];
  ruleCheck: RuleCheckResult;
}

/**
 * POST /api/schedules/{month}/generate (M6): up to three suggestions, stored as status SUGGESTION (a new
 * run replaces them). The top-level fields are variant 1, variants = all of them, best first.
 * The PDL's entries are not in it: the grid shows them from the plan as they are.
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
  /** which variant this is (set by variantsOf; the answer itself means variant 1) */
  variant?: number;
  variants?: SuggestionVariant[];
}

/**
 * POST/GET /api/schedules/{month}/generate-job: "Plan vorschlagen" in the background. RUNNING with run 1-3 and
 * percent, DONE with result (the generate answer), FAILED with error (the text the direct call would give).
 */
export interface GenerateJob {
  jobId: string;
  month: string;
  status: 'RUNNING' | 'DONE' | 'FAILED';
  run: number;
  runs: number;
  percent: number;
  result?: Suggestion;
  error?: { status: number; detail: string };
}

/** Every variant of an answer as its own suggestion, best first (an answer without variants = just itself). */
export function variantsOf(answer: Suggestion): (Suggestion & { variant: number })[] {
  if (!answer.variants?.length) return [{ ...answer, variant: 1, variants: undefined }];
  return answer.variants.map((v) => ({
    ...v,
    month: answer.month,
    status: 'SUGGESTION' as const,
    variants: undefined,
  }));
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

/** "Vom Vorschlag · nicht bei „lieber“ · andere Station" for the tooltip of a suggested shift. */
export function suggestedHint(g: GeneratedEntry): string {
  const parts = ['Vom Vorschlag'];
  if (g.againstLikes) parts.push('nicht bei „lieber“ der Person');
  if (g.otherStation) parts.push('nicht auf der eigenen Station');
  return parts.join(' · ');
}

/** "2 Schichten gegen „lieber“ · 1 auf einer anderen Station"; '' when every place fits the wishes. */
export function wishesText(suggestion: Suggestion): string {
  const likes = suggestion.generated.filter((g) => g.againstLikes).length;
  const station = suggestion.generated.filter((g) => g.otherStation).length;
  const shifts = (n: number) => `${n} ${n === 1 ? 'Schicht' : 'Schichten'}`;
  const parts: string[] = [];
  if (likes) parts.push(`${shifts(likes)} gegen „lieber“`);
  if (station) parts.push(`${shifts(station)} auf einer anderen Station`);
  return parts.join(' · ');
}

/** Cells that hold a shift of the suggestion get the "Vom Vorschlag" look and a tooltip. */
export function markSuggested(rows: GridRow[], suggestion: Suggestion): GridRow[] {
  const days = new Map<string, Map<string, GeneratedEntry>>();
  for (const g of suggestion.generated) {
    days.set(g.employeeId, (days.get(g.employeeId) ?? new Map()).set(g.date, g));
  }
  return rows.map((r) => {
    const mine = days.get(r.id);
    if (!mine) return r;
    const cells = new Map(r.cells);
    for (const [date, g] of mine) {
      const cell = cells.get(date);
      if (cell) cells.set(date, { ...cell, tone: 'suggested', hint: suggestedHint(g) });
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
