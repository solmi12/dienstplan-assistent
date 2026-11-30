import { Building, ContractPeriod, StaffGroup } from '../employees/employee';
import { HOURS_PATTERN } from '../employees/employee-form-model';
import { ShiftCodeFormValue, toRequest, validateForm } from '../shiftcodes/shift-code-form-model';
import { defaultBlocksDay } from '../shiftcodes/shift-code';
import { PreferenceSuggestion } from '../canonly/can-only';
import { RuleCheckResult } from '../rulecheck/violations';
import { validateStation } from '../stations/station-api';
import { ImportPreview, ImportQuestion, PersonPreview, QuestionType } from './import-preview';

/** What the PDL can answer to a question (POST /api/imports). */
export type Action =
  | 'REPLACE'
  | 'CREATE'
  | 'SKIP'
  | 'MATCH'
  | 'ACTIVATE'
  | 'SET'
  | 'LATER'
  | 'TAKE_FILE'
  | 'KEEP'
  | 'DEFINE'
  | 'CREATE_STATION'
  | 'IGNORE'
  | 'KEEP_APP';

export interface ActionOption {
  action: Action;
  label: string;
}

/** The choices per question type, in the order they are shown. MONTH_MISSING is answered with "month". */
export const ACTIONS: Record<QuestionType, ActionOption[]> = {
  MONTH_MISSING: [],
  MONTH_EXISTS: [{ action: 'REPLACE', label: 'Vorhandenen Plan ersetzen' }],
  NEW_PERSON: [
    { action: 'CREATE', label: 'Anlegen' },
    { action: 'SKIP', label: 'Nicht übernehmen' },
  ],
  SIMILAR_PERSON: [
    { action: 'MATCH', label: 'Ist diese Person' },
    { action: 'CREATE', label: 'Neue Person anlegen' },
    { action: 'SKIP', label: 'Nicht übernehmen' },
  ],
  INACTIVE_PERSON: [
    { action: 'ACTIVATE', label: 'Wieder aktivieren' },
    { action: 'SKIP', label: 'Nicht übernehmen' },
  ],
  CONTRACT_MISSING: [
    { action: 'SET', label: 'Stunden eintragen' },
    { action: 'LATER', label: 'Später festlegen' },
  ],
  CONTRACT_CHANGED: [
    { action: 'TAKE_FILE', label: 'Aus der Datei übernehmen' },
    { action: 'KEEP', label: 'Bisherigen behalten' },
  ],
  UNKNOWN_CODE: [
    { action: 'DEFINE', label: 'Code anlegen' },
    { action: 'SKIP', label: 'Diese Zellen auslassen' },
  ],
  UNKNOWN_MARK: [
    { action: 'CREATE_STATION', label: 'Als neue Station anlegen' },
    { action: 'IGNORE', label: 'Ignorieren' },
  ],
  INACTIVE_STATION: [
    { action: 'ACTIVATE', label: 'Wieder aktivieren' },
    { action: 'IGNORE', label: 'Ignorieren' },
  ],
  ENTRY_CONFLICT: [
    { action: 'KEEP_APP', label: 'Eintrag der App behalten (empfohlen)' },
    { action: 'TAKE_FILE', label: 'Aus der Datei übernehmen' },
  ],
};

/** The PDL's answer while it is being filled in. Only the fields of the chosen action are sent. */
export interface AnswerDraft {
  action: Action | null;
  /** CREATE: null = "Gruppe später festlegen" */
  group: StaffGroup | null;
  /** CREATE: a station code (existing, re-activated or created in this import), null = later */
  homeStationCode: string | null;
  /** MATCH */
  employeeId: string | null;
  activate: boolean | null;
  contract: 'TAKE_FILE' | 'KEEP' | null;
  /** SET, as typed ("38,5" is fine; sent as "38.50") */
  hours: string;
  period: ContractPeriod;
  /** DEFINE: the same values as the shift-code form */
  code: ShiftCodeFormValue | null;
  /** CREATE_STATION */
  stationName: string;
}

/** One answer as the backend expects it. */
export type ImportAnswer = { questionId: string; action: Action } & Record<string, unknown>;

/**
 * Empty draft. Nothing is chosen for the PDL, except the only candidate of a similar person and
 * "Eintrag der App behalten" for a conflict with an app entry (the PDL entered it on purpose).
 */
export function emptyDraft(q: ImportQuestion): AnswerDraft {
  return {
    action: q.type === 'ENTRY_CONFLICT' ? 'KEEP_APP' : null,
    group: null,
    homeStationCode: null,
    employeeId: q.candidates?.length === 1 ? q.candidates[0].employeeId : null,
    activate: null,
    contract: null,
    hours: '',
    period: 'WOCHE',
    code: q.type === 'UNKNOWN_CODE' ? emptyCode(q.code ?? '') : null,
    stationName: '',
  };
}

function emptyCode(code: string): ShiftCodeFormValue {
  return {
    code,
    label: '',
    category: 'FRUEH',
    start: '',
    end: '',
    split: false,
    start2: '',
    end2: '',
    breakMinutes: '',
    hours: '',
    countsForCare: true,
    blocksDay: defaultBlocksDay('FRUEH'),
    fachkraft: false,
    helfer: false,
    azubi: false,
    building: 'UNSET',
    // not sent: the backend decides the date; the form check only needs a value
    validFrom: '2000-01-01',
  };
}

export type Drafts = Record<string, AnswerDraft>;

/** Drafts for all questions; answers already given to the same question id are kept (after "Vorschau neu laden"). */
export function draftsFor(questions: ImportQuestion[], old: Drafts = {}): Drafts {
  return Object.fromEntries(questions.map((q) => [q.id, old[q.id] ?? emptyDraft(q)]));
}

/** "person:14" for the person in row 14. */
const personKey = (row: number | null) => `person:${row}`;

/**
 * A contract question is not shown when the PDL skips that person: the backend ignores it then,
 * but still wants one answer per question, so LATER / KEEP is sent.
 * A conflict with an app entry is shown only while it concerns the employee the person ends up as
 * (see conflictApplies); the backend needs no answer for the others.
 */
export function isHidden(q: ImportQuestion, drafts: Drafts): boolean {
  if (q.type === 'ENTRY_CONFLICT') return !conflictApplies(q, drafts);
  if (q.type !== 'CONTRACT_MISSING' && q.type !== 'CONTRACT_CHANGED') return false;
  return drafts[personKey(q.row)]?.action === 'SKIP';
}

/**
 * Does the conflict concern the employee the file's person becomes? Known person (no person question):
 * yes. Similar person: only when matched to this candidate (and not "not activated" = skipped).
 * Inactive person: only when re-activated. Skipped, created new or not decided yet: no.
 */
export function conflictApplies(q: ImportQuestion, drafts: Drafts): boolean {
  const person = drafts[personKey(q.row)];
  if (!person) return true;
  switch (person.action) {
    case 'MATCH':
      return person.employeeId === q.conflict?.employeeId && person.activate !== false;
    case 'ACTIVATE':
      return true;
    default:
      return false;
  }
}

/** MATCH must say which contract counts only when the backend found that they differ. */
export function needsContractChoice(q: ImportQuestion, d: AnswerDraft): boolean {
  return q.candidates?.find((c) => c.employeeId === d.employeeId)?.contractDiffers === true;
}

export function needsActivateChoice(q: ImportQuestion, d: AnswerDraft): boolean {
  return q.candidates?.find((c) => c.employeeId === d.employeeId)?.active === false;
}

export interface StationOption {
  code: string;
  label: string;
}

/** Stations a new person can get: active ones, plus those re-activated or created in this import. */
export function stationOptions(
  buildings: Building[],
  questions: ImportQuestion[],
  drafts: Drafts,
): StationOption[] {
  const options: StationOption[] = buildings
    .filter((b) => b.active)
    .map((b) => ({ code: b.code, label: `${b.name} (${b.code})` }));
  for (const q of questions) {
    const d = drafts[q.id];
    if (!q.code || !d) continue;
    if (q.type === 'INACTIVE_STATION' && d.action === 'ACTIVATE') {
      const b = buildings.find((x) => x.code === q.code);
      options.push({ code: q.code, label: `${b?.name ?? q.code} (${q.code}) – wird aktiviert` });
    }
    if (q.type === 'UNKNOWN_MARK' && d.action === 'CREATE_STATION') {
      options.push({ code: q.code, label: `${d.stationName.trim() || q.code} (${q.code}) – neu` });
    }
  }
  return options;
}

/** The person's station marks in the file, most used first: "AB 18×, NB 2×". Only a hint, nothing is chosen. */
export function marksHint(person: PersonPreview | undefined): string {
  if (!person) return '';
  const counts = new Map<string, number>();
  for (const d of person.days) for (const m of d.marks) counts.set(m, (counts.get(m) ?? 0) + 1);
  return [...counts.entries()]
    .sort((a, b) => b[1] - a[1])
    .map(([m, n]) => `${m} ${n}×`)
    .join(', ');
}

/** Error key as the backend names fields: "person:14" or "person:14.group". */
export const key = (q: ImportQuestion, field?: string) => (field ? `${q.id}.${field}` : q.id);

export type AnswerErrors = Record<string, string>;

/** All checks the form can do before sending; German message per field. Empty = ready to import. */
export function validateAnswers(
  preview: ImportPreview,
  drafts: Drafts,
  stations: StationOption[],
): AnswerErrors {
  const e: AnswerErrors = {};
  for (const q of preview.questions) {
    if (q.type === 'MONTH_MISSING' || isHidden(q, drafts)) continue;
    const d = drafts[q.id];
    if (!d?.action) {
      e[key(q)] =
        q.type === 'MONTH_EXISTS'
          ? 'Zum Importieren bitte „Ersetzen“ wählen'
          : 'Bitte eine Antwort wählen';
      continue;
    }
    switch (d.action) {
      case 'CREATE':
        if (d.homeStationCode && !stations.some((s) => s.code === d.homeStationCode)) {
          e[key(q, 'homeStationCode')] = 'Diese Station gibt es nicht mehr, bitte neu wählen';
        }
        break;
      case 'MATCH':
        if (!d.employeeId) e[key(q, 'employeeId')] = 'Bitte die Person wählen';
        else {
          if (needsActivateChoice(q, d) && d.activate === null)
            e[key(q, 'activate')] = 'Bitte wählen';
          if (needsContractChoice(q, d) && !d.contract) {
            e[key(q, 'contract')] = 'Bitte wählen, welcher Vertrag gilt';
          }
        }
        break;
      case 'SET': {
        const h = d.hours.trim();
        if (!h) e[key(q, 'hours')] = 'Stunden fehlen';
        else if (!HOURS_PATTERN.test(h)) e[key(q, 'hours')] = 'Wie im Vertrag, z. B. 38,50';
        else if (Number(h.replace(',', '.')) <= 0)
          e[key(q, 'hours')] = 'Stunden müssen größer als 0 sein';
        break;
      }
      case 'DEFINE':
        for (const [field, message] of Object.entries(validateForm(d.code!, null))) {
          e[key(q, field)] = message!;
        }
        break;
      case 'CREATE_STATION': {
        const name = validateStation({ code: q.code ?? '', name: d.stationName }).name;
        if (name) e[key(q, 'name')] = name;
        break;
      }
    }
  }
  return e;
}

/** Hours with a point and 2 decimals, as the backend wants them: "38,5" -> "38.50". Digits are not changed. */
export function hoursForBackend(typed: string): string {
  const [whole, part = ''] = typed.trim().replace(',', '.').split('.');
  return `${whole}.${part.padEnd(2, '0')}`;
}

/** One answer per question (MONTH_MISSING is answered by "month"). Call only when validateAnswers is empty. */
export function toAnswers(preview: ImportPreview, drafts: Drafts): ImportAnswer[] {
  const answers: ImportAnswer[] = [];
  for (const q of preview.questions) {
    if (q.type === 'MONTH_MISSING') continue;
    const d = drafts[q.id];
    if (q.type === 'ENTRY_CONFLICT' && isHidden(q, drafts)) continue; // not this person's employee
    if (isHidden(q, drafts)) {
      answers.push({ questionId: q.id, action: q.type === 'CONTRACT_MISSING' ? 'LATER' : 'KEEP' });
      continue;
    }
    const a: ImportAnswer = { questionId: q.id, action: d.action! };
    switch (d.action) {
      case 'CREATE':
        a['group'] = d.group;
        a['homeStationCode'] = d.homeStationCode;
        break;
      case 'MATCH':
        a['employeeId'] = d.employeeId;
        if (needsActivateChoice(q, d)) a['activate'] = d.activate;
        if (needsContractChoice(q, d)) a['contract'] = d.contract;
        break;
      case 'SET':
        a['hours'] = hoursForBackend(d.hours);
        a['period'] = d.period;
        break;
      case 'DEFINE': {
        const r = toRequest(d.code!, null);
        Object.assign(a, {
          label: r.label,
          category: r.category,
          start: r.start,
          end: r.end,
          start2: r.start2,
          end2: r.end2,
          breakMinutes: r.breakMinutes,
          hours: r.hours,
          countsForCare: r.countsForCare,
          blocksDay: r.blocksDay,
        });
        break;
      }
      case 'CREATE_STATION':
        a['name'] = d.stationName.trim();
        break;
    }
    answers.push(a);
  }
  return answers;
}

/** Fields of a 400 answer mapped to our keys; a field for a hidden or unknown question goes to the general text. */
export function serverErrors(fields: { field: string; message: string }[]): AnswerErrors {
  const e: AnswerErrors = {};
  for (const { field, message } of fields) e[field] ??= message;
  return e;
}

/** POST /api/imports, 201. */
export interface ImportResult {
  scheduleId: string;
  month: string;
  created: {
    employees: { id: string; name: string }[];
    stations: { id: string; code: string; name: string }[];
    codes: { id: string; code: string }[];
  };
  skipped: {
    people: { row: number; name: string }[];
    cells: { cell: string; code: string; name: string }[];
  };
  ruleCheck: RuleCheckResult;
  /** File cells not taken because the PDL's entry in the app stays (KEEP_APP). */
  keptAppEntries?: KeptAppEntry[];
  /**
   * "Kann nur" / "lieber" rows this import wrote or changed (learned over all saved months; confirmed
   * rows are never touched). The PDL confirms them on the staff page.
   */
  preferenceSuggestions?: PreferenceSuggestion[];
}

/** A file cell that was not taken: the app entry stays. */
export interface KeptAppEntry {
  cell: string;
  /** the person as written in the file */
  name: string;
  date: string;
  appCode: string;
  fileCode: string;
}
