import { Building, Employee } from '../employees/employee';

/** An invented person for tests (never a real name); override any field. */
export function employee(overrides: Partial<Employee>): Employee {
  return {
    id: overrides.name ?? 'id',
    name: 'Muster, Anna',
    title: 'Pflegefachkraft',
    group: 'FACHKRAFT',
    homeBuildingId: 'b1',
    active: true,
    contract: {
      id: 'c1',
      name: 'Vollzeit',
      hours: '40.00',
      period: 'WOCHE',
      validFrom: '2020-01-01',
      validTo: null,
    },
    missingSetup: [],
    needsSetup: false,
    ...overrides,
  };
}

/** Invented buildings for tests. */
export const TEST_BUILDINGS: Building[] = [
  { id: 'b1', code: 'AB', name: 'Altbau' },
  { id: 'b2', code: 'NB', name: 'Neubau' },
];
