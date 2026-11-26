import { Strength } from './rule-setting';
import { STAFFING_SHIFTS, StaffingShift } from './staffing';

/** What a template needs: a number, weekdays, or two shifts (after / next). */
export type TemplateParam = 'COUNT' | 'WEEKDAYS' | 'SHIFTS';

/** A template the PDL can add rules from (GET /api/rule-templates). */
export interface RuleTemplate {
  /** e.g. MAX_DAYS_IN_ROW */
  template: string;
  label: string;
  param: TemplateParam;
  /** Unit of the number, e.g. "Tage"; null if no number */
  countLabel: string | null;
  /** Smallest allowed number (COUNT only) */
  minCount: number | null;
  /** Suggestion from the project plan, or null (then the PDL sets it) */
  suggestedCount: number | null;
  suggestedStrength: Strength | null;
}

export type Weekday = 'MONDAY' | 'TUESDAY' | 'WEDNESDAY' | 'THURSDAY' | 'FRIDAY' | 'SATURDAY' | 'SUNDAY';

export const WEEKDAYS: { key: Weekday; short: string; label: string }[] = [
  { key: 'MONDAY', short: 'Mo', label: 'Montag' },
  { key: 'TUESDAY', short: 'Di', label: 'Dienstag' },
  { key: 'WEDNESDAY', short: 'Mi', label: 'Mittwoch' },
  { key: 'THURSDAY', short: 'Do', label: 'Donnerstag' },
  { key: 'FRIDAY', short: 'Fr', label: 'Freitag' },
  { key: 'SATURDAY', short: 'Sa', label: 'Samstag' },
  { key: 'SUNDAY', short: 'So', label: 'Sonntag' },
];

/** A rule the PDL added, as valid on a day (GET /api/template-rules?date=). */
export interface TemplateRule {
  /** Stays the same over all versions */
  id: string;
  template: string;
  label: string;
  /** null = everybody */
  employeeId: string | null;
  count: number | null;
  weekdays: Weekday[];
  after: StaffingShift | null;
  next: StaffingShift | null;
  strength: Strength;
  weight: number | null;
  validFrom: string;
  /** Last day, or null = open end */
  validTo: string | null;
}

const shiftLabel = (s: StaffingShift | null) => STAFFING_SHIFTS.find((x) => x.key === s)?.label ?? '';

/** The rule's own numbers in words: "6 Tage", "Mi, Fr", "nach Nacht kein Früh am nächsten Tag". */
export function ruleDetails(rule: TemplateRule, template: RuleTemplate | undefined): string {
  const param = template?.param ?? (rule.count != null ? 'COUNT' : rule.weekdays.length > 0 ? 'WEEKDAYS' : 'SHIFTS');
  if (param === 'COUNT') return `${rule.count ?? ''} ${template?.countLabel ?? ''}`.trim();
  if (param === 'WEEKDAYS') {
    return WEEKDAYS.filter((d) => rule.weekdays.includes(d.key))
      .map((d) => d.short)
      .join(', ');
  }
  return `nach ${shiftLabel(rule.after)} kein ${shiftLabel(rule.next)} am nächsten Tag`;
}
