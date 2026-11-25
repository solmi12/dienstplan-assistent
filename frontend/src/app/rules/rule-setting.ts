import { formatHours } from '../shiftcodes/shift-code';

export type Strength = 'HARD' | 'SOFT';

/**
 * One entry of the rule catalogue as it applies on a day (GET /api/rule-settings, backend RuleSettingDto).
 * The catalogue is fixed; the PDL sets on/off, hard/soft (+ weight) and numbers from a date on.
 */
export interface RuleSetting {
  /** e.g. REST_TIME */
  type: string;
  /** German name from the backend */
  label: string;
  /** RULE reports violations; SWITCH is only on/off and changes how others count */
  kind: 'RULE' | 'SWITCH';
  active: boolean;
  /** null for a SWITCH */
  strength: Strength | null;
  /** 1–5 for a SOFT rule, else null */
  weight: number | null;
  /** The number of rules that have one (REST_TIME, MAX_HOURS_PER_DAY), else null */
  hours: number | null;
  /** The legal value (ArbZG), shown next to it; null = none */
  lawHours: number | null;
  /** Since when this setting applies; null = default, never changed */
  validFrom: string | null;
  isDefault: boolean;
}

/** "Hart", "Weich · Gewicht 3"; empty for a switch. */
export function strengthText(s: Pick<RuleSetting, 'strength' | 'weight'>): string {
  if (s.strength === 'HARD') return 'Hart';
  if (s.strength === 'SOFT') return s.weight != null ? `Weich · Gewicht ${s.weight}` : 'Weich';
  return '';
}

/** "11 h", or "10,5 h"; empty when the rule has no number. Never recalculated. */
export function hoursText(hours: number | null): string {
  return hours == null ? '' : formatHours(hours);
}

/** True when the PDL chose a number other than the law's. Neutral: no judgement which way is better. */
export function differsFromLaw(s: Pick<RuleSetting, 'hours' | 'lawHours'>): boolean {
  return s.hours != null && s.lawHours != null && Number(s.hours) !== Number(s.lawHours);
}

/** Rules whose numbers are set per station and shift under "Besetzung". */
export function usesStaffingNumbers(type: string): boolean {
  return type === 'MIN_STAFF' || type === 'MIN_FACHKRAFT' || type === 'IDEAL_STAFF';
}
