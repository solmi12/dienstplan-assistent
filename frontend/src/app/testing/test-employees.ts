import { Building, Employee } from '../employees/employee';

/** An invented person for tests (never a real name); override any field. */
export function employee(overrides: Partial<Employee>): Employee {
  return {
    id: overrides.name ?? 'id',
    name: 'Muster, Anna',
    title: 'Pflegefachkraft',
    group: 'FACHKRAFT',
    homeBuildingId: 'b1',
    otherBuildingIds: [],
    active: true,
    activeFrom: '2020-01-01',
    activeUntil: null,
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
  { id: 'b1', code: 'AB', name: 'Altbau', active: true, staffingMissing: false },
  { id: 'b2', code: 'NB', name: 'Neubau', active: true, staffingMissing: false },
];

/** An invented station for tests; override any field. */
export function station(overrides: Partial<Building>): Building {
  return { id: 'b9', code: 'TS', name: 'Teststation', active: true, staffingMissing: false, ...overrides };
}
