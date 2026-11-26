import { Violation } from '../rulecheck/violations';

/** An invented violation; override any field. */
export function violation(overrides: Partial<Violation>): Violation {
  return {
    rule: 'GROUP_MISSING',
    strength: 'HARD',
    date: '2026-12-01',
    employeeId: 'e1',
    buildingId: null,
    message: 'Gruppe fehlt – bitte festlegen',
    hint: null,
    ...overrides,
  };
}
