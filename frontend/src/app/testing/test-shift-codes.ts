import { ShiftCode } from '../shiftcodes/shift-code';

/** A typical shift code for tests (F6 Frühdienst as in docs/shift-codes.csv); override any field. */
export function shiftCode(overrides: Partial<ShiftCode>): ShiftCode {
  return {
    id: overrides.code ?? 'id',
    code: 'F6',
    label: 'Frühdienst',
    category: 'FRUEH',
    kind: 'MAIN',
    start: '06:15:00',
    end: '13:45:00',
    start2: null,
    end2: null,
    breakMinutes: 30,
    hours: '7.00',
    countsForCare: true,
    allowedQualifications: ['FACHKRAFT', 'HELFER'],
    buildingId: null,
    allBuildings: true,
    locked: false,
    blocksDay: false,
    active: true,
    validFrom: '2020-01-01',
    validTo: null,
    missingSetup: [],
    needsSetup: false,
    usedInPlans: false,
    ...overrides,
  };
}
