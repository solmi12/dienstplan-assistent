/** What a person counts as for the rules. Picked by the PDL, never guessed from the title. */
export type StaffGroup = 'FACHKRAFT' | 'HELFER' | 'AZUBI' | 'VERWALTUNG' | 'SONSTIGE';

/** WOCHE = "40,00 Std./Woche", JAHR = "104,00 Std./Jahr" */
export type ContractPeriod = 'WOCHE' | 'JAHR';

/** The contract valid today, or the next one if it starts later (backend EmployeeDto.ContractDto). */
export interface Contract {
  id: string;
  /** Free text, e.g. "Teilzeit" */
  name: string;
  /** Exactly as stored, e.g. "20.00". Never recalculated. */
  hours: string;
  period: ContractPeriod;
  validFrom: string;
  validTo: string | null;
}

/** A person as returned by GET /api/employees (backend EmployeeDto). */
export interface Employee {
  id: string;
  name: string;
  /** Free text, display only; may be empty */
  title: string | null;
  /** null = "Gruppe fehlt", to be set by the PDL */
  group: StaffGroup | null;
  homeBuildingId: string | null;
  /** Stations the person also works in, besides the home station */
  otherBuildingIds: string[];
  /** true = active today (worked out by the backend from the dates below) */
  active: boolean;
  /** "Aktiv ab", always set, "2026-01-01" */
  activeFrom: string;
  /** "Aktiv bis", last working day; null = open */
  activeUntil: string | null;
  /** null = no contract */
  contract: Contract | null;
  /** What the PDL still has to set: GROUP and/or CONTRACT */
  missingSetup: string[];
  needsSetup: boolean;
  /** Name and wishes removed on request (GDPR Art. 17); nothing can be changed any more */
  anonymized?: boolean;
}

/** A station (technical name "building", always shown as "Station"). GET /api/buildings (backend StationDto). */
export interface Building {
  id: string;
  /** Short code as in the plan cells, e.g. "AB" */
  code: string;
  name: string;
  /** false = no longer used: hidden from selection, kept in old plans */
  active: boolean;
  /** true = no staffing numbers for this station yet ("Besetzung fehlt") */
  staffingMissing: boolean;
}

export const GROUP_LABELS: Record<StaffGroup, string> = {
  FACHKRAFT: 'Fachkraft',
  HELFER: 'Helfer',
  AZUBI: 'Azubi',
  VERWALTUNG: 'Verwaltung',
  SONSTIGE: 'Sonstige',
};

export function groupLabel(group: StaffGroup | null): string {
  return group ? GROUP_LABELS[group] : '';
}

const SETUP_LABELS: Record<string, string> = {
  GROUP: 'Gruppe fehlt',
  CONTRACT: 'Vertrag fehlt',
};

/** ["GROUP", "CONTRACT"] -> ["Gruppe fehlt", "Vertrag fehlt"] */
export function missingSetupLabels(missing: string[]): string[] {
  return missing.map((m) => SETUP_LABELS[m] ?? m);
}

/** Contract hours as written, German style: "20.00", WOCHE -> "20,00 Std./Woche". No calculation. */
export function contractHours(contract: Pick<Contract, 'hours' | 'period'>): string {
  const unit = contract.period === 'JAHR' ? 'Jahr' : 'Woche';
  return `${contract.hours.replace('.', ',')} Std./${unit}`;
}

/** "2026-12-01" -> "01.12.2026" */
export function formatDate(iso: string): string {
  const [y, m, d] = iso.split('-');
  return `${d}.${m}.${y}`;
}

/** "ab 01.12.2026" when the contract starts after today, "bis 31.12.2026" when it ends; else empty. */
export function contractDates(
  contract: Pick<Contract, 'validFrom' | 'validTo'>,
  today: string,
): string {
  const parts: string[] = [];
  if (contract.validFrom > today) parts.push(`ab ${formatDate(contract.validFrom)}`);
  if (contract.validTo) parts.push(`bis ${formatDate(contract.validTo)}`);
  return parts.join(', ');
}

/**
 * The person's dates when they matter: "ab 01.02.2027" (starts later), "bis 31.03.2027" (leaves),
 * "ausgeschieden am 31.10.2026" (left). Empty for someone active with no end date.
 */
export function activeDatesText(
  e: Pick<Employee, 'activeFrom' | 'activeUntil'>,
  today: string,
): string {
  if (e.activeUntil && e.activeUntil < today)
    return `ausgeschieden am ${formatDate(e.activeUntil)}`;
  const parts: string[] = [];
  if (e.activeFrom > today) parts.push(`ab ${formatDate(e.activeFrom)}`);
  if (e.activeUntil) parts.push(`bis ${formatDate(e.activeUntil)}`);
  return parts.join(', ');
}

/** Case-insensitive match on name or title; empty search matches everyone. */
export function matchesSearch(employee: Pick<Employee, 'name' | 'title'>, search: string): boolean {
  const q = search.trim().toLocaleLowerCase('de');
  if (!q) return true;
  return [employee.name, employee.title ?? ''].some((s) => s.toLocaleLowerCase('de').includes(q));
}
