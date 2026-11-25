import { ShiftCategory, ShiftCode, defaultBlocksDay, formatTime } from './shift-code';
import { ShiftCodeRequest } from './shift-code-api';

/** The values of the edit form (everything as text/boolean, like the inputs). */
export interface ShiftCodeFormValue {
  code: string;
  label: string;
  category: ShiftCategory;
  start: string;
  end: string;
  split: boolean;
  start2: string;
  end2: string;
  breakMinutes: string;
  hours: string;
  countsForCare: boolean;
  blocksDay: boolean;
  fachkraft: boolean;
  helfer: boolean;
  azubi: boolean;
  /** 'ALL' = all stations, 'KEEP' = keep the station it has, 'UNSET' = not set yet */
  building: 'ALL' | 'KEEP' | 'UNSET';
  validFrom: string;
}

export type FormErrors = Partial<Record<keyof ShiftCodeFormValue, string>>;

/** Fills the form from an existing code exactly as stored (also 12:00–12:00), or empty for a new one. */
export function formValueFrom(code: ShiftCode | null, today: string): ShiftCodeFormValue {
  const quals = code?.allowedQualifications ?? [];
  return {
    code: code?.code ?? '',
    label: code?.label ?? '',
    category: code?.category ?? 'FRUEH',
    start: formatTime(code?.start ?? null),
    end: formatTime(code?.end ?? null),
    split: !!code?.start2,
    start2: formatTime(code?.start2 ?? null),
    end2: formatTime(code?.end2 ?? null),
    breakMinutes: code?.breakMinutes != null ? String(code.breakMinutes) : '',
    hours: code?.hours != null ? String(code.hours) : '',
    countsForCare: code?.countsForCare ?? false,
    blocksDay: code?.blocksDay ?? defaultBlocksDay(code?.category ?? 'FRUEH'),
    fachkraft: quals.includes('FACHKRAFT'),
    helfer: quals.includes('HELFER'),
    azubi: quals.includes('AZUBI'),
    building: code?.allBuildings ? 'ALL' : code?.buildingId ? 'KEEP' : 'UNSET',
    validFrom: code?.validFrom ?? today,
  };
}

const HOURS_PATTERN = /^\d{1,2}([.,]\d{1,2})?$/;

/** Same checks as the backend (ShiftCodeRequest), with German messages next to the field. Empty = fine. */
export function validateForm(v: ShiftCodeFormValue, original: ShiftCode | null): FormErrors {
  const e: FormErrors = {};
  const code = v.code.trim();
  if (!code) e.code = 'Kürzel fehlt';
  else if (/\s/.test(code)) e.code = 'Kürzel ohne Leerzeichen';
  else if (code.length > 20) e.code = 'Höchstens 20 Zeichen';

  const label = v.label.trim();
  if (!label) e.label = 'Bezeichnung fehlt';
  else if (label.length > 100) e.label = 'Höchstens 100 Zeichen';

  if (!v.start !== !v.end) e.end = 'Beginn und Ende gehören zusammen';
  if (v.split) {
    if (!v.start) e.start2 = 'Zweiter Zeitraum nur zusammen mit dem ersten';
    else if (!v.start2 || !v.end2) e.end2 = 'Zweiter Zeitraum braucht Beginn und Ende';
  }

  const pause = v.breakMinutes.trim();
  if (pause && !/^\d+$/.test(pause)) e.breakMinutes = 'Ganze Minuten, z. B. 30';

  const hours = v.hours.trim();
  if (hours && !HOURS_PATTERN.test(hours)) e.hours = 'Wie in der Legende, z. B. 7.00';

  if (!v.validFrom) e.validFrom = 'Gültig ab fehlt';
  else if (original) {
    if (v.validFrom < original.validFrom) {
      e.validFrom = `Nicht vor dem ${germanDate(original.validFrom)}`;
    } else if (original.usedInPlans && v.validFrom === original.validFrom) {
      e.validFrom = 'Der Code wird in Plänen verwendet: bitte ein späteres Datum wählen (neue Version)';
    }
  }
  return e;
}

/** Builds what the backend expects. Hours stay as written (only a German comma becomes a point). */
export function toRequest(v: ShiftCodeFormValue, original: ShiftCode | null): ShiftCodeRequest {
  const quals = [
    ...(v.fachkraft ? ['FACHKRAFT'] : []),
    ...(v.helfer ? ['HELFER'] : []),
    ...(v.azubi ? ['AZUBI'] : []),
  ];
  const pause = v.breakMinutes.trim();
  const hours = v.hours.trim().replace(',', '.');
  return {
    code: v.code.trim(),
    label: v.label.trim(),
    category: v.category,
    start: v.start || null,
    end: v.end || null,
    start2: v.split ? v.start2 || null : null,
    end2: v.split ? v.end2 || null : null,
    breakMinutes: pause ? Number(pause) : null,
    hours: hours || null,
    countsForCare: v.countsForCare,
    blocksDay: v.blocksDay,
    allowedQualifications: quals.length > 0 ? quals : null, // nothing ticked = not set yet
    buildingId: v.building === 'KEEP' ? (original?.buildingId ?? null) : null,
    allBuildings: v.building === 'ALL',
    validFrom: v.validFrom,
  };
}

/** What saving will do, shown under "Gültig ab". */
export function versionHint(v: ShiftCodeFormValue, original: ShiftCode | null): string {
  if (!original || !v.validFrom) return '';
  if (v.validFrom === original.validFrom) return 'Ändert diese Version direkt.';
  if (v.validFrom > original.validFrom) {
    return `Neue Version ab ${germanDate(v.validFrom)}. Bis dahin gilt die bisherige, alte Pläne behalten sie.`;
  }
  return '';
}

/** "2026-11-25" -> "25.11.2026" */
export function germanDate(iso: string): string {
  const [y, m, d] = iso.split('-');
  return `${d}.${m}.${y}`;
}
