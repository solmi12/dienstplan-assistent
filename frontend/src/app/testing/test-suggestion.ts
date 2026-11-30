import { GeneratedEntry, OpenSlot, Suggestion } from '../plan/suggestion';
import { entry } from './test-schedule';

/** A shift of an invented suggestion (S1 Spät in AB for e1 by default); override any field. */
export function generated(o: Partial<GeneratedEntry> = {}): GeneratedEntry {
  return {
    ...entry({ date: '2026-12-03', code: 'S1', label: 'Spätdienst', category: 'SPAET' }),
    assignmentId: `g-${o.employeeId ?? 'e1'}-${o.date ?? '2026-12-03'}`,
    employeeId: 'e1',
    source: 'SOLVER',
    ...o,
  };
}

export function openSlot(o: Partial<OpenSlot> = {}): OpenSlot {
  return {
    date: '2026-12-10',
    buildingId: 'b1',
    stationCode: 'AB',
    shift: 'FRUEH',
    group: 'FACHKRAFT',
    ...o,
  };
}

/** An invented suggestion for December 2026; override any field. */
export function suggestion(o: Partial<Suggestion> = {}): Suggestion {
  return {
    suggestionId: 'sug1',
    month: '2026-12',
    status: 'SUGGESTION',
    score: { hard: 0, ask: 0, soft: 0 },
    generated: [generated()],
    openSlots: [],
    ruleCheck: { hardCount: 0, softCount: 0, violations: [] },
    ...o,
  };
}
