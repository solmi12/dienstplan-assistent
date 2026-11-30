import { formatDate } from '../employees/employee';

/** Result of a rule check (backend RuleCheckResponse; also part of POST /api/imports). */
export interface RuleCheckResult {
  hardCount: number;
  softCount: number;
  /** sorted by date, then rule type */
  violations: Violation[];
}

export interface Violation {
  /** rule type, e.g. REST_TIME, GROUP_MISSING, or a template like MAX_DAYS_IN_ROW */
  rule: string;
  strength: 'HARD' | 'SOFT';
  date: string;
  /** the person concerned, or null (a whole shift) */
  employeeId: string | null;
  buildingId: string | null;
  /** German text for the PDL */
  message: string;
  /** a question or suggestion for the PDL, or null */
  hint: string | null;
}

/** Short headings for the list. Unknown rule types show their name, so nothing disappears. */
const RULE_TITLES: Record<string, string> = {
  REST_TIME: 'Ruhezeit zu kurz',
  MAX_HOURS_PER_DAY: 'Zu viele Stunden an einem Tag',
  MIN_FACHKRAFT: 'Zu wenige Fachkräfte',
  MIN_STAFF: 'Zu wenige Helfer',
  IDEAL_STAFF: 'Unter der Besser-Besetzung',
  ALLOWED_GROUP: 'Dienst nicht für diese Gruppe',
  ALLOWED_BUILDING: 'Nicht erlaubte Station',
  GROUP_MISSING: 'Gruppe fehlt',
  CAN_ONLY: 'Kann nur',
  FIXED_ENTRY: 'Ganzer Tag mit Dienst daneben',
  ACTIVE_DATES: 'Dienst außerhalb von „Aktiv ab / bis“',
  WEEKENDS: 'Wochenenden (frei / gearbeitet)',
  MAX_DAYS_IN_ROW: 'Zu viele Tage am Stück',
  MAX_NIGHTS_IN_ROW: 'Zu viele Nächte am Stück',
  MAX_WEEKENDS_PER_MONTH: 'Zu viele Wochenenden',
  NEVER_ON_WEEKDAYS: 'An diesem Wochentag nicht',
  NOT_NEXT_DAY: 'Dienstfolge nicht erlaubt',
  FREE_DAYS_AFTER_NIGHTS: 'Zu wenig frei nach Nächten',
};

export function ruleTitle(rule: string): string {
  return RULE_TITLES[rule] ?? rule;
}

/** What the PDL can do about it: a link to the place where it is fixed. Only for person rules. */
const RULE_FIXES: Record<string, string> = {
  GROUP_MISSING: 'Gruppe festlegen',
  ALLOWED_BUILDING: 'Stationen der Person prüfen',
  CAN_ONLY: '„Kann nur“ prüfen',
  ACTIVE_DATES: '„Aktiv ab / bis“ prüfen',
};

/** One person (or one station for shift rules) inside a rule, with all their violations of it. */
export interface ViolationSubject {
  /** employee id, station id, or '' (all stations / unknown) */
  id: string;
  name: string;
  isPerson: boolean;
  count: number;
  /** "1.–5., 8. Dez." */
  days: string;
  /** different texts of this subject's violations, in order (often only one) */
  messages: string[];
  hints: string[];
  violations: Violation[];
}

export interface RuleGroup {
  rule: string;
  title: string;
  hard: number;
  soft: number;
  count: number;
  /** label of the link to the employee form, or null */
  fix: string | null;
  subjects: ViolationSubject[];
}

export interface Names {
  people: Map<string, string>;
  stations: Map<string, string>;
}

/**
 * Groups a long list: per rule (hard ones first, then the most frequent), inside per person, or per
 * station for whole-shift rules (staffing). Nothing is left out; counts add up to the list.
 */
export function groupViolations(violations: Violation[], names: Names): RuleGroup[] {
  const byRule = new Map<string, Violation[]>();
  for (const v of violations) byRule.set(v.rule, [...(byRule.get(v.rule) ?? []), v]);

  const groups = [...byRule.entries()].map(([rule, list]): RuleGroup => {
    const bySubject = new Map<string, Violation[]>();
    for (const v of list) {
      const id = v.employeeId ?? (v.buildingId ? `station:${v.buildingId}` : '');
      bySubject.set(id, [...(bySubject.get(id) ?? []), v]);
    }
    const subjects = [...bySubject.entries()].map(([id, vs]): ViolationSubject => {
      const isPerson = vs[0].employeeId !== null;
      const realId = isPerson ? vs[0].employeeId! : (vs[0].buildingId ?? '');
      const name = isPerson
        ? (names.people.get(realId) ?? 'Unbekannte Person')
        : realId
          ? (names.stations.get(realId) ?? 'Station')
          : 'Alle Stationen';
      return {
        id: realId,
        name,
        isPerson,
        count: vs.length,
        days: compactDays(vs.map((v) => v.date)),
        messages: unique(vs.map((v) => v.message)),
        hints: unique(vs.map((v) => v.hint).filter((h): h is string => !!h)),
        violations: vs,
      };
    });
    subjects.sort((a, b) => b.count - a.count || a.name.localeCompare(b.name, 'de'));
    const hard = list.filter((v) => v.strength === 'HARD').length;
    return {
      rule,
      title: ruleTitle(rule),
      hard,
      soft: list.length - hard,
      count: list.length,
      fix: RULE_FIXES[rule] ?? null,
      subjects,
    };
  });
  return groups.sort(
    (a, b) =>
      Number(b.hard > 0) - Number(a.hard > 0) ||
      b.count - a.count ||
      a.title.localeCompare(b.title, 'de'),
  );
}

function unique<T>(list: T[]): T[] {
  return [...new Set(list)];
}

const MONTHS = [
  'Jan.',
  'Feb.',
  'März',
  'Apr.',
  'Mai',
  'Juni',
  'Juli',
  'Aug.',
  'Sep.',
  'Okt.',
  'Nov.',
  'Dez.',
];

/**
 * Days as a short text, following days joined: ["2026-12-01", "2026-12-02", "2026-12-03", "2026-12-08"]
 * -> "1.–3., 8. Dez.". Dates of several months are written out in full.
 */
export function compactDays(dates: string[]): string {
  const sorted = unique(dates).sort();
  if (sorted.length === 0) return '';
  const month = sorted[0].slice(0, 7);
  if (sorted.some((d) => d.slice(0, 7) !== month)) return sorted.map(formatDate).join(', ');
  const days = sorted.map((d) => Number(d.slice(8, 10)));
  const parts: string[] = [];
  let start = days[0];
  let prev = days[0];
  for (const day of [...days.slice(1), NaN]) {
    if (day === prev + 1) {
      prev = day;
      continue;
    }
    parts.push(start === prev ? `${start}.` : `${start}.–${prev}.`);
    start = prev = day;
  }
  return `${parts.join(', ')} ${MONTHS[Number(month.slice(5, 7)) - 1]}`;
}
