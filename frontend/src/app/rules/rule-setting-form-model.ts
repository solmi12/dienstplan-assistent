import { RuleSetting, Strength } from './rule-setting';
import { RuleSettingRequest } from './rule-settings-api';

/** The values of the edit form, as the inputs hold them. */
export interface RuleSettingFormValue {
  active: boolean;
  strength: Strength;
  /** '' = not chosen yet (needed when SOFT) */
  weight: string;
  /** As typed, e.g. "11" or "10,5" */
  hours: string;
  validFrom: string;
}

export type FormErrors = Partial<Record<keyof RuleSettingFormValue, string>>;

/** Fills the form from the setting as it applies now. "Gültig ab" starts at the given day. */
export function formValueFrom(setting: RuleSetting, from: string): RuleSettingFormValue {
  return {
    active: setting.active,
    strength: setting.strength ?? 'HARD',
    weight: setting.weight != null ? String(setting.weight) : '',
    hours: setting.hours != null ? String(setting.hours).replace('.', ',') : '',
    validFrom: from,
  };
}

const HOURS_PATTERN = /^\d{1,2}([.,]\d{1,2})?$/;

/** Same checks as the backend, German message next to the field. Empty = fine. */
export function validateForm(v: RuleSettingFormValue, setting: RuleSetting): FormErrors {
  const e: FormErrors = {};
  const isRule = setting.kind === 'RULE';
  if (isRule && v.strength === 'SOFT' && !v.weight) e.weight = 'Eine weiche Regel braucht ein Gewicht (1 bis 5)';
  if (isRule && setting.hours != null) {
    const h = v.hours.trim();
    if (!h) e.hours = 'Stunden fehlen';
    else if (!HOURS_PATTERN.test(h)) e.hours = 'Zahl, z. B. 11 oder 10,5';
    else {
      const n = Number(h.replace(',', '.'));
      if (n <= 0) e.hours = 'Stunden: mehr als 0';
      else if (n > 24) e.hours = 'Stunden: höchstens 24';
    }
  }
  if (!v.validFrom) e.validFrom = 'Gültig ab fehlt';
  else if (setting.validFrom && v.validFrom < setting.validFrom) {
    e.validFrom = `Nicht vor dem ${germanDate(setting.validFrom)} (dann beginnt die jetzige Einstellung)`;
  }
  return e;
}

/** Builds what the backend expects; fields a rule does not have are sent as null. */
export function toRequest(v: RuleSettingFormValue, setting: RuleSetting): RuleSettingRequest {
  const isRule = setting.kind === 'RULE';
  const soft = isRule && v.strength === 'SOFT';
  return {
    active: v.active,
    strength: isRule ? v.strength : null,
    weight: soft ? Number(v.weight) : null,
    hours: isRule && setting.hours != null ? Number(v.hours.trim().replace(',', '.')) : null,
    validFrom: v.validFrom,
  };
}

/** What saving will do, shown under "Gültig ab". */
export function versionHint(v: Pick<RuleSettingFormValue, 'validFrom'>, setting: RuleSetting): string {
  if (!v.validFrom) return '';
  if (setting.validFrom && v.validFrom === setting.validFrom) return 'Ändert die Einstellung ab diesem Tag direkt.';
  return `Gilt ab ${germanDate(v.validFrom)}. Bis dahin gilt die bisherige Einstellung.`;
}

/** "2026-12-01" -> "01.12.2026" */
export function germanDate(iso: string): string {
  const [y, m, d] = iso.split('-');
  return `${d}.${m}.${y}`;
}
