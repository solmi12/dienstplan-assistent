import { Contract, ContractPeriod, Employee, StaffGroup, formatDate } from './employee';
import { ActiveDatesRequest, ContractRequest, EmployeeRequest } from './employee-api';

/** The values of the form, as the inputs hold them. */
export interface EmployeeFormValue {
  name: string;
  title: string;
  /** '' = not set yet ("Gruppe fehlt") */
  group: StaffGroup | '';
  /** Home station id, '' = not set yet */
  building: string;
  /** "Arbeitet auch auf": other station ids */
  otherBuildings: string[];
  /** "Aktiv ab", "YYYY-MM-DD", required */
  activeFrom: string;
  /** "Aktiv bis", '' = open */
  activeUntil: string;
  /** New person: enter the first contract now. Existing person: the "Neuer Vertrag" fields are open. */
  withContract: boolean;
  contractName: string;
  hours: string;
  period: ContractPeriod;
  validFrom: string;
}

export type FormErrors = Partial<Record<keyof EmployeeFormValue, string>>;

/** Fills the form from a person exactly as stored, or empty for a new one. Nothing is pre-selected. */
export function formValueFrom(employee: Employee | null, today: string): EmployeeFormValue {
  return {
    name: employee?.name ?? '',
    title: employee?.title ?? '',
    group: employee?.group ?? '',
    building: employee?.homeBuildingId ?? '',
    otherBuildings: [...(employee?.otherBuildingIds ?? [])],
    activeFrom: employee?.activeFrom ?? today,
    activeUntil: employee?.activeUntil ?? '',
    withContract: false,
    contractName: '',
    hours: '',
    period: 'WOCHE',
    validFrom: today,
  };
}

/** Hours as written: up to 4 digits, optional 1–2 decimals, point or German comma ("27,00"). */
/** Contract hours as written, e.g. 40,00 or 104.00. */
export const HOURS_PATTERN = /^\d{1,4}([.,]\d{1,2})?$/;

/** Same checks as the backend (EmployeeRequest), German message next to the field. Empty = fine. */
export function validatePerson(v: EmployeeFormValue): FormErrors {
  const e: FormErrors = {};
  const name = v.name.trim();
  if (!name) e.name = 'Name fehlt';
  else if (name.length > 200) e.name = 'Höchstens 200 Zeichen';
  if (v.title.trim().length > 200) e.title = 'Höchstens 200 Zeichen';
  return e;
}

/**
 * Same checks as the backend (ContractRequest). `previous` = the contract shown now: a new one must start
 * after it starts (the backend checks this again against the latest contract).
 */
export function validateContract(
  v: EmployeeFormValue,
  previous: Contract | null = null,
): FormErrors {
  const e: FormErrors = {};
  const contractName = v.contractName.trim();
  if (!contractName) e.contractName = 'Vertragsname fehlt';
  else if (contractName.length > 100) e.contractName = 'Höchstens 100 Zeichen';
  const hours = v.hours.trim();
  if (!hours) e.hours = 'Stunden fehlen';
  else if (!HOURS_PATTERN.test(hours)) e.hours = 'Wie im Vertrag, z. B. 40,00';
  else if (Number(hours.replace(',', '.')) <= 0) e.hours = 'Stunden müssen größer als 0 sein';
  if (!v.validFrom) e.validFrom = 'Gültig ab fehlt';
  else if (previous && v.validFrom <= previous.validFrom) {
    e.validFrom = `Muss nach dem ${formatDate(previous.validFrom)} liegen (Beginn des bisherigen Vertrags)`;
  }
  return e;
}

/** Same checks as the backend: "Aktiv ab" required, "Aktiv bis" (optional) not before it. */
export function validateDates(
  v: Pick<EmployeeFormValue, 'activeFrom' | 'activeUntil'>,
): FormErrors {
  const e: FormErrors = {};
  if (!v.activeFrom) e.activeFrom = 'Aktiv ab fehlt';
  else if (v.activeUntil && v.activeUntil < v.activeFrom) {
    e.activeUntil = 'Aktiv bis darf nicht vor Aktiv ab liegen';
  }
  return e;
}

/** The dates as the backend wants them ('' = open = null). */
export function toActiveDatesRequest(
  v: Pick<EmployeeFormValue, 'activeFrom' | 'activeUntil'>,
): ActiveDatesRequest {
  return { activeFrom: v.activeFrom, activeUntil: v.activeUntil || null };
}

/** The dates in the form differ from the person's stored ones. */
export function datesChanged(
  v: Pick<EmployeeFormValue, 'activeFrom' | 'activeUntil'>,
  e: Employee,
): boolean {
  return v.activeFrom !== e.activeFrom || (v.activeUntil || null) !== e.activeUntil;
}

/** A new person: name, title and dates, plus the first contract when it is entered now. */
export function validateForm(v: EmployeeFormValue): FormErrors {
  return {
    ...validatePerson(v),
    ...validateDates(v),
    ...(v.withContract ? validateContract(v) : {}),
  };
}

/** The contract part of the form, hours as written (only a German comma becomes a point). */
export function toContractRequest(v: EmployeeFormValue): ContractRequest {
  return {
    name: v.contractName.trim(),
    hours: v.hours.trim().replace(',', '.'),
    period: v.period,
    validFrom: v.validFrom,
  };
}

/** What happens to the current contract, shown under "Gültig ab". */
export function contractHint(
  v: Pick<EmployeeFormValue, 'validFrom'>,
  previous: Contract | null,
): string {
  if (!previous || !v.validFrom || v.validFrom <= previous.validFrom) return '';
  const [y, m, d] = v.validFrom.split('-').map(Number);
  const dayBefore = new Date(y, m - 1, d - 1);
  const pad = (n: number) => String(n).padStart(2, '0');
  const iso = `${dayBefore.getFullYear()}-${pad(dayBefore.getMonth() + 1)}-${pad(dayBefore.getDate())}`;
  return `„${previous.name}“ endet am ${formatDate(iso)}. Alte Monate behalten ihre Stunden.`;
}

/** Builds what the backend expects. Hours stay as written (only a German comma becomes a point). */
export function toRequest(v: EmployeeFormValue, isNew: boolean): EmployeeRequest {
  return {
    name: v.name.trim(),
    title: v.title.trim() || null,
    group: v.group || null,
    homeBuildingId: v.building || null,
    otherBuildingIds: v.otherBuildings.filter((id) => id !== v.building),
    contract: isNew && v.withContract ? toContractRequest(v) : null,
    ...(isNew ? toActiveDatesRequest(v) : {}),
  };
}

/** Backend field path -> form field, so each message shows next to its input. */
const SERVER_FIELDS: Record<string, keyof EmployeeFormValue> = {
  name: 'name',
  title: 'title',
  group: 'group',
  homeBuildingId: 'building',
  otherBuildingIds: 'otherBuildings',
  activeFrom: 'activeFrom',
  activeUntil: 'activeUntil',
  'contract.name': 'contractName',
  'contract.hours': 'hours',
  'contract.period': 'period',
  'contract.validFrom': 'validFrom',
};

/**
 * Splits the backend's field errors into form fields and the rest (shown above the buttons).
 * `contractOnly`: the answer of POST /employees/{id}/contracts, whose fields have no "contract." prefix.
 */
export function mapServerErrors(
  errors: { field: string; message: string }[],
  contractOnly = false,
): {
  fields: FormErrors;
  other: string[];
} {
  const fields: FormErrors = {};
  const other: string[] = [];
  for (const { field, message } of errors) {
    // A list entry ("otherBuildingIds[0]") belongs to the list's field.
    const path = field.replace(/\[\d+\]$/, '');
    const key = SERVER_FIELDS[contractOnly ? `contract.${path}` : path];
    if (key && !fields[key]) fields[key] = message;
    else if (!key) other.push(message);
  }
  return { fields, other };
}

/**
 * Stations to offer under "Arbeitet auch auf": the active ones except the home station, plus any already
 * chosen station that is inactive now (so it is not dropped without the PDL seeing it).
 */
export function otherStationOptions<T extends { id: string; active: boolean }>(
  stations: T[],
  home: string,
  chosen: string[],
): T[] {
  return stations.filter((s) => s.id !== home && (s.active || chosen.includes(s.id)));
}
