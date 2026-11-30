import { Candidate, ImportPreview, ImportQuestion, PersonPreview } from '../import/import-preview';

/** An invented person of an imported file (never a real name); override any field. */
export function importedPerson(overrides: Partial<PersonPreview>): PersonPreview {
  return {
    row: 6,
    name: 'Muster, Anna',
    title: 'Pflegefachkraft',
    contractText: '38,50 Std./Woche',
    contract: { hours: '38.50', period: 'WOCHE' },
    soll: 154,
    saldoVm: -2.5,
    ist: 150,
    saldo: -6.5,
    match: 'KNOWN',
    employeeId: 'e1',
    days: [
      { date: '2026-12-01', code: 'F6', marks: ['AB'], cell: 'C6' },
      { date: '2026-12-02', code: null, marks: [], cell: 'D6' },
    ],
    ...overrides,
  };
}

/** A question with only id, type and text set; override the fields of its type. */
export function question(
  overrides: Partial<ImportQuestion> & Pick<ImportQuestion, 'type'>,
): ImportQuestion {
  return {
    id: 'q',
    text: 'Frage?',
    row: null,
    name: null,
    title: null,
    candidates: null,
    contractText: null,
    currentContract: null,
    code: null,
    cells: null,
    conflict: null,
    ...overrides,
  };
}

export function preview(overrides: Partial<ImportPreview>): ImportPreview {
  return {
    month: '2026-12',
    holidays: [],
    canImport: true,
    problems: [],
    people: [importedPerson({})],
    questions: [],
    ...overrides,
  };
}

/** An invented employee the backend offers for a similar or inactive person. */
export function candidate(overrides: Partial<Candidate>): Candidate {
  return {
    employeeId: 'e1',
    name: 'Muster, Anne',
    active: true,
    contract: { hours: '40.00', period: 'WOCHE' },
    contractDiffers: false,
    ...overrides,
  };
}
