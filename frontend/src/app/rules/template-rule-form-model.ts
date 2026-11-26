import { Strength } from './rule-setting';
import { germanDate } from './rule-setting-form-model';
import { StaffingShift } from './staffing';
import { RuleTemplate, TemplateRule, Weekday } from './template-rule';
import { TemplateRuleRequest } from './template-rule-api';

/** The values of the form, as the inputs hold them. */
export interface TemplateRuleFormValue {
  template: string;
  /** '' = everybody */
  employee: string;
  count: string;
  weekdays: Weekday[];
  after: StaffingShift | '';
  next: StaffingShift | '';
  /** '' = not chosen yet (no suggestion) */
  strength: Strength | '';
  weight: string;
  validFrom: string;
}

export type FormErrors = Partial<Record<keyof TemplateRuleFormValue, string>>;

/**
 * A new rule: pre-filled only with the template's suggestion (from the project plan); without one the
 * fields stay empty and the PDL sets them. An existing rule: its values as stored.
 */
export function formValueFrom(template: RuleTemplate | undefined, rule: TemplateRule | null, from: string): TemplateRuleFormValue {
  if (rule) {
    return {
      template: rule.template,
      employee: rule.employeeId ?? '',
      count: rule.count != null ? String(rule.count) : '',
      weekdays: [...rule.weekdays],
      after: rule.after ?? '',
      next: rule.next ?? '',
      strength: rule.strength,
      weight: rule.weight != null ? String(rule.weight) : '',
      validFrom: from < rule.validFrom ? rule.validFrom : from,
    };
  }
  return {
    template: template?.template ?? '',
    employee: '',
    count: template?.suggestedCount != null ? String(template.suggestedCount) : '',
    weekdays: [],
    after: '',
    next: '',
    strength: template?.suggestedStrength ?? '',
    weight: '',
    validFrom: from,
  };
}

/** Same checks as the backend, German message next to the field. Empty = fine. */
export function validateForm(v: TemplateRuleFormValue, template: RuleTemplate | undefined, rule: TemplateRule | null): FormErrors {
  const e: FormErrors = {};
  if (!template) {
    e.template = 'Bitte eine Vorlage wählen';
    return e;
  }
  if (template.param === 'COUNT') {
    const c = v.count.trim();
    const min = template.minCount ?? 0;
    if (!c) e.count = `Zahl fehlt (${template.countLabel ?? ''})`.replace(' ()', '');
    else if (!/^\d{1,2}$/.test(c)) e.count = 'Ganze Zahl';
    else if (Number(c) < min) e.count = `Zahl: mindestens ${min}`;
    else if (Number(c) > 31) e.count = 'Zahl: höchstens 31';
  }
  if (template.param === 'WEEKDAYS' && v.weekdays.length === 0) e.weekdays = 'Mindestens einen Wochentag wählen';
  if (template.param === 'SHIFTS') {
    if (!v.after) e.after = 'Erster Dienst fehlt';
    if (!v.next) e.next = 'Dienst am nächsten Tag fehlt';
  }
  if (!v.strength) e.strength = 'Hart oder weich wählen';
  else if (v.strength === 'SOFT' && !v.weight) e.weight = 'Eine weiche Regel braucht ein Gewicht (1 bis 5)';
  if (!v.validFrom) e.validFrom = 'Gültig ab fehlt';
  else if (rule && v.validFrom < rule.validFrom) e.validFrom = `Nicht vor dem ${germanDate(rule.validFrom)}`;
  return e;
}

/** Builds what the backend expects: only the template's own field, the rest null. */
export function toRequest(v: TemplateRuleFormValue, template: RuleTemplate): TemplateRuleRequest {
  const strength = v.strength as Strength;
  return {
    template: template.template,
    employeeId: v.employee || null,
    count: template.param === 'COUNT' ? Number(v.count.trim()) : null,
    weekdays: template.param === 'WEEKDAYS' ? [...v.weekdays] : null,
    after: template.param === 'SHIFTS' ? (v.after as StaffingShift) : null,
    next: template.param === 'SHIFTS' ? (v.next as StaffingShift) : null,
    strength,
    weight: strength === 'SOFT' ? Number(v.weight) : null,
    validFrom: v.validFrom,
  };
}

/** Backend field path -> form field. */
const SERVER_FIELDS: Record<string, keyof TemplateRuleFormValue> = {
  template: 'template',
  employeeId: 'employee',
  count: 'count',
  weekdays: 'weekdays',
  after: 'after',
  next: 'next',
  strength: 'strength',
  weight: 'weight',
  validFrom: 'validFrom',
};

/** The backend's field errors next to their inputs ("weekdays[0]" belongs to weekdays). */
export function mapServerErrors(errors: { field: string; message: string }[]): FormErrors {
  const out: FormErrors = {};
  for (const { field, message } of errors) {
    const key = SERVER_FIELDS[field.replace(/\[\d+\]$/, '')];
    if (key && !out[key]) out[key] = message;
  }
  return out;
}
