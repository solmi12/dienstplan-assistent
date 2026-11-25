import { ContractPeriod, Employee, StaffGroup } from './employee';
import { EmployeeRequest } from './employee-api';

/** The values of the form, as the inputs hold them. */
export interface EmployeeFormValue {
  name: string;
  title: string;
  /** '' = not set yet ("Gruppe fehlt") */
  group: StaffGroup | '';
  /** Building id, '' = not set yet */
  building: string;
  /** Only for a new person: enter the first contract now */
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
    withContract: false,
    contractName: '',
    hours: '',
    period: 'WOCHE',
    validFrom: today,
  };
}

/** Hours as written: up to 4 digits, optional 1–2 decimals, point or German comma ("27,00"). */
const HOURS_PATTERN = /^\d{1,4}([.,]\d{1,2})?$/;

/** Same checks as the backend (EmployeeRequest, ContractRequest), German message next to the field. */
export function validateForm(v: EmployeeFormValue): FormErrors {
  const e: FormErrors = {};
  const name = v.name.trim();
  if (!name) e.name = 'Name fehlt';
  else if (name.length > 200) e.name = 'Höchstens 200 Zeichen';
  if (v.title.trim().length > 200) e.title = 'Höchstens 200 Zeichen';

  if (v.withContract) {
    const contractName = v.contractName.trim();
    if (!contractName) e.contractName = 'Vertragsname fehlt';
    else if (contractName.length > 100) e.contractName = 'Höchstens 100 Zeichen';
    const hours = v.hours.trim();
    if (!hours) e.hours = 'Stunden fehlen';
    else if (!HOURS_PATTERN.test(hours)) e.hours = 'Wie im Vertrag, z. B. 40,00';
    else if (Number(hours.replace(',', '.')) <= 0) e.hours = 'Stunden müssen größer als 0 sein';
    if (!v.validFrom) e.validFrom = 'Gültig ab fehlt';
  }
  return e;
}

/** Builds what the backend expects. Hours stay as written (only a German comma becomes a point). */
export function toRequest(v: EmployeeFormValue, isNew: boolean): EmployeeRequest {
  return {
    name: v.name.trim(),
    title: v.title.trim() || null,
    group: v.group || null,
    homeBuildingId: v.building || null,
    contract:
      isNew && v.withContract
        ? {
            name: v.contractName.trim(),
            hours: v.hours.trim().replace(',', '.'),
            period: v.period,
            validFrom: v.validFrom,
          }
        : null,
  };
}

/** Backend field path -> form field, so each message shows next to its input. */
const SERVER_FIELDS: Record<string, keyof EmployeeFormValue> = {
  name: 'name',
  title: 'title',
  group: 'group',
  homeBuildingId: 'building',
  'contract.name': 'contractName',
  'contract.hours': 'hours',
  'contract.period': 'period',
  'contract.validFrom': 'validFrom',
};

/** Splits the backend's field errors into form fields and the rest (shown above the buttons). */
export function mapServerErrors(errors: { field: string; message: string }[]): {
  fields: FormErrors;
  other: string[];
} {
  const fields: FormErrors = {};
  const other: string[] = [];
  for (const { field, message } of errors) {
    const key = SERVER_FIELDS[field];
    if (key && !fields[key]) fields[key] = message;
    else if (!key) other.push(message);
  }
  return { fields, other };
}
