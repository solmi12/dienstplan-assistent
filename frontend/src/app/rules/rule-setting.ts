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
  /**
   * RULE reports violations; SWITCH is only on/off and changes how others count;
   * LEARNING sets how the import learns "kann nur" / "lieber" (PREFERENCE_LEARNING);
   * WEIGHT only weighs suggestions ("Ersatz finden", later the planner), never in the rule check
   */
  kind: 'RULE' | 'SWITCH' | 'LEARNING' | 'WEIGHT';
  active: boolean;
  /** null for a SWITCH */
  strength: Strength | null;
  /** 1–5 for a SOFT rule, else null */
  weight: number | null;
  /** The number of rules that have one (REST_TIME, MAX_HOURS_PER_DAY), else null */
  hours: number | null;
  /** The legal value (ArbZG), shown next to it; null = none */
  lawHours: number | null;
  /** LEARNING only (else null/missing): share of a person's care shifts for a suggestion, 1–100 */
  onlyPercent?: number | null;
  likesPercent?: number | null;
  /** LEARNING only: shifts a person needs before a suggestion comes; null = "nicht festgelegt" */
  minShifts?: number | null;
  /** WEEKENDS only (else null/missing): per care worker and month, at least this many free / worked weekends */
  minFreeWeekends?: number | null;
  minWorkedWeekends?: number | null;
  /** Since when this setting applies; null = default, never changed */
  validFrom: string | null;
  isDefault: boolean;
  /** The rule takes a number in hours, also when none is set yet (HOURS_NEAR_SOLL has no default) */
  hasHours?: boolean;
  /** Always soft (LIKES, HOME_STATION: wishes for the plan suggestion); the backend refuses HARD */
  softOnly?: boolean;
}

/** The rule has an hours field (older answers without hasHours: when it has a number). */
export function takesHours(s: Pick<RuleSetting, 'hasHours' | 'hours'>): boolean {
  return s.hasHours ?? s.hours != null;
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

/** "Kann nur ab 80 % · lieber ab 70 % · mind. 20 Dienste" (or "Mindestzahl nicht festgelegt"). */
export function learningText(
  s: Pick<RuleSetting, 'onlyPercent' | 'likesPercent' | 'minShifts'>,
): string {
  const min =
    s.minShifts != null ? `mind. ${s.minShifts} Dienste` : 'Mindestzahl Dienste nicht festgelegt';
  return `Kann nur ab ${s.onlyPercent ?? '–'} % · lieber ab ${s.likesPercent ?? '–'} % · ${min}`;
}

/** The rule with the two weekend numbers (free and worked weekends per month). */
export function hasWeekends(s: Pick<RuleSetting, 'type'>): boolean {
  return s.type === 'WEEKENDS';
}

/** "mind. 1 frei · mind. 1 gearbeitet" */
export function weekendsText(s: Pick<RuleSetting, 'minFreeWeekends' | 'minWorkedWeekends'>): string {
  return `mind. ${s.minFreeWeekends ?? '–'} frei · mind. ${s.minWorkedWeekends ?? '–'} gearbeitet`;
}
