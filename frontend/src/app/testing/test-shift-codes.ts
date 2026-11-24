import { ShiftCode } from '../shiftcodes/shift-code';

/** A typical shift code for tests (F6 Frühdienst); override any field. */
export function shiftCode(overrides: Partial<ShiftCode>): ShiftCode {
  return {
    id: overrides.code ?? 'id',
    code: 'F6',
    label: 'Frühdienst',
    category: 'FRUEH',
    kind: 'MAIN',
    start: '06:15:00',
    end: '13:45:00',
    breakMinutes: 30,
    hours: 7,
    countsForCare: true,
    allowedQualifications: ['FACHKRAFT', 'HELFER'],
    locked: false,
    buildingId: null,
    validFrom: '2020-01-01',
    validTo: null,
    ...overrides,
  };
}
