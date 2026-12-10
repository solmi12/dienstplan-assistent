import { RuleSetting, Strength, hasWeekends, takesHours } from './rule-setting';
import { RuleSettingRequest } from './rule-settings-api';

/** The values of the edit form, as the inputs hold them. */
export interface RuleSettingFormValue {
  active: boolean;
  strength: Strength;
  /** '' = not chosen yet (needed when SOFT) */
  weight: string;
  /** As typed, e.g. "11" or "10,5" */
  hours: string;
  /** LEARNING: whole percents as typed; minShifts '' = "nicht festgelegt" */
  onlyPercent: string;
  likesPercent: string;
  minShifts: string;
  /** WEEKENDS: whole numbers as typed */
  minFreeWeekends: string;
  minWorkedWeekends: string;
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
    onlyPercent: setting.onlyPercent != null ? String(setting.onlyPercent) : '',
    likesPercent: setting.likesPercent != null ? String(setting.likesPercent) : '',
    minShifts: setting.minShifts != null ? String(setting.minShifts) : '',
    minFreeWeekends: setting.minFreeWeekends != null ? String(setting.minFreeWeekends) : '',
    minWorkedWeekends: setting.minWorkedWeekends != null ? String(setting.minWorkedWeekends) : '',
    validFrom: from,
  };
}

const HOURS_PATTERN = /^\d{1,2}([.,]\d{1,2})?$/;

/** Same checks as the backend, German message next to the field. Empty = fine. */
export function validateForm(v: RuleSettingFormValue, setting: RuleSetting): FormErrors {
  const e: FormErrors = {};
  const isRule = setting.kind === 'RULE';
  if (isRule && v.strength === 'SOFT' && !v.weight)
    e.weight = 'Eine weiche Regel braucht ein Gewicht (1 bis 5)';
  if (isRule && takesHours(setting)) {
    const h = v.hours.trim();
    if (!h) e.hours = 'Stunden fehlen';
    else if (!HOURS_PATTERN.test(h)) e.hours = 'Zahl, z. B. 11 oder 10,5';
    else {
      const n = Number(h.replace(',', '.'));
      if (n <= 0) e.hours = 'Stunden: mehr als 0';
      else if (n > 24) e.hours = 'Stunden: höchstens 24';
    }
  }
  if (setting.kind === 'LEARNING') Object.assign(e, validateLearning(v));
  if (hasWeekends(setting)) {
    const free = countError(v.minFreeWeekends);
    const worked = countError(v.minWorkedWeekends);
    if (free) e.minFreeWeekends = free;
    if (worked) e.minWorkedWeekends = worked;
    if (!free && !worked && Number(v.minFreeWeekends) + Number(v.minWorkedWeekends) > MAX_WEEKENDS) {
      e.minFreeWeekends = e.minWorkedWeekends = WEEKENDS_SUM_ERROR;
    }
  }
  if (setting.kind === 'WEIGHT' && !v.weight) e.weight = 'Gewicht fehlt (1 bis 5)';
  if (!v.validFrom) e.validFrom = 'Gültig ab fehlt';
  else if (setting.validFrom && v.validFrom < setting.validFrom) {
    e.validFrom = `Nicht vor dem ${germanDate(setting.validFrom)} (dann beginnt die jetzige Einstellung)`;
  }
  return e;
}

/** Every month has at least 4 weekends, so free + worked together may be at most 4 (same check as the backend). */
const MAX_WEEKENDS = 4;
const WEEKENDS_SUM_ERROR =
  'Frei + gearbeitet zusammen höchstens 4 (jeder Monat hat mindestens 4 Wochenenden)';

/** A whole number of weekends, 0 or more. */
function countError(typed: string): string {
  const t = typed.trim();
  if (!t) return 'Zahl fehlt';
  if (!/^\d{1,2}$/.test(t)) return 'Ganze Zahl ab 0';
  return '';
}

function percentError(typed: string): string {
  const t = typed.trim();
  if (!t) return 'Prozent fehlen';
  if (!/^\d{1,3}$/.test(t) || Number(t) < 1 || Number(t) > 100) return 'Prozent: 1 bis 100';
  return '';
}

/** Same checks as the backend for PREFERENCE_LEARNING. */
function validateLearning(v: RuleSettingFormValue): FormErrors {
  const e: FormErrors = {};
  const only = percentError(v.onlyPercent);
  const likes = percentError(v.likesPercent);
  if (only) e.onlyPercent = only;
  if (likes) e.likesPercent = likes;
  if (!only && !likes && Number(v.likesPercent) >= Number(v.onlyPercent)) {
    e.likesPercent = '„Lieber“ muss unter „Kann nur“ liegen';
  }
  const min = v.minShifts.trim();
  if (min && (!/^\d+$/.test(min) || Number(min) < 1))
    e.minShifts = 'Ganze Zahl ab 1, oder leer lassen';
  return e;
}

/** Builds what the backend expects; fields a rule does not have are sent as null. */
export function toRequest(v: RuleSettingFormValue, setting: RuleSetting): RuleSettingRequest {
  const isRule = setting.kind === 'RULE';
  const soft = (isRule && v.strength === 'SOFT') || setting.kind === 'WEIGHT';
  return {
    active: v.active,
    strength: isRule ? v.strength : null,
    weight: soft ? Number(v.weight) : null,
    hours: isRule && takesHours(setting) ? Number(v.hours.trim().replace(',', '.')) : null,
    ...(setting.kind === 'LEARNING'
      ? {
          onlyPercent: Number(v.onlyPercent.trim()),
          likesPercent: Number(v.likesPercent.trim()),
          minShifts: v.minShifts.trim() ? Number(v.minShifts.trim()) : null,
        }
      : {}),
    ...(hasWeekends(setting)
      ? {
          minFreeWeekends: Number(v.minFreeWeekends.trim()),
          minWorkedWeekends: Number(v.minWorkedWeekends.trim()),
        }
      : {}),
    validFrom: v.validFrom,
  };
}

/** What saving will do, shown under "Gültig ab". */
export function versionHint(
  v: Pick<RuleSettingFormValue, 'validFrom'>,
  setting: RuleSetting,
): string {
  if (!v.validFrom) return '';
  if (setting.validFrom && v.validFrom === setting.validFrom)
    return 'Ändert die Einstellung ab diesem Tag direkt.';
  return `Gilt ab ${germanDate(v.validFrom)}. Bis dahin gilt die bisherige Einstellung.`;
}

/** "2026-12-01" -> "01.12.2026" */
export function germanDate(iso: string): string {
  const [y, m, d] = iso.split('-');
  return `${d}.${m}.${y}`;
}
