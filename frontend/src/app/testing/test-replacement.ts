import { Candidate, ReplacementResult } from '../replacement/replacement';

/** An invented candidate (never a real name); override any field. */
export function candidate(o: Partial<Candidate>): Candidate {
  return {
    employeeId: 'e2',
    name: 'Beispiel, Ben',
    group: 'HELFER',
    rank: 1,
    penalty: 0,
    newSaldo: null,
    fillsStaffing: true,
    lastResort: false,
    reasons: [{ kind: 'OK', text: 'Testgrund passt' }],
    ...o,
  };
}

/** One invented day of a replacement answer (F6 Früh in AB on 1.12.). */
export function replacementResult(o: Partial<ReplacementResult> = {}): ReplacementResult {
  return {
    date: '2026-12-01',
    shift: {
      assignmentId: 'a-2026-12-01-F6',
      code: 'F6',
      label: 'Frühdienst',
      category: 'FRUEH',
      start: '06:15',
      end: '13:45',
      start2: null,
      end2: null,
      hours: 7,
      stationCode: 'AB',
    },
    note: null,
    candidates: [],
    excluded: [],
    ...o,
  };
}
