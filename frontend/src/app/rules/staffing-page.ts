import { HttpClient, httpResource } from '@angular/common/http';
import { Component, computed, inject, linkedSignal, signal } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { CurrentUser } from '../auth/current-user';
import { Building } from '../employees/employee';
import { fieldErrors } from '../employees/employee-api';
import { APP_SETTINGS } from '../settings';
import { errorMessage } from '../shiftcodes/shift-code-api';
import { todayIso } from '../shiftcodes/shift-code';
import { germanDate } from './rule-setting-form-model';
import { RulesTabs } from './rules-tabs';
import {
  CELL_FIELDS,
  CellField,
  GridErrors,
  STAFFING_SHIFTS,
  StaffingLine,
  StaffingList,
  StaffingSave,
  StaffingSuggestion,
  applySuggestion,
  cellsOf,
  firstOfNextMonth,
  periodText,
  rowKey,
  sameGrid,
  suggestionText,
  stationTables,
  toGrid,
  toLines,
  validFromError,
  validateGrid,
} from './staffing';

/**
 * Staffing per station and shift, same every day (GET/PUT /api/staffing-requirements).
 * Lists are valid from a day on: the page shows the list of a chosen day; the PDL saves a whole new list
 * from a "Gültig ab" day (the list before ends the day before, old plans keep their staffing).
 * PDL and WBL see it; the PDL types the numbers into the tables.
 * "Vorschlag aus Import" shows numbers counted from the imported months (whole home); the PDL may take
 * them into the table and then saves as usual. Nothing is saved without her click.
 */
@Component({
  selector: 'app-staffing-page',
  imports: [RulesTabs],
  templateUrl: './staffing-page.html',
  styleUrl: './staffing-page.scss',
})
export class StaffingPage {
  private readonly settings = inject(APP_SETTINGS);
  private readonly http = inject(HttpClient);
  private readonly url = `${this.settings.apiUrl}/staffing-requirements`;
  protected readonly user = inject(CurrentUser);
  protected readonly shifts = STAFFING_SHIFTS;
  protected readonly columns: { field: CellField; ideal: boolean; label: string }[] = [
    { field: 'minFachkraft', ideal: false, label: 'Minimum Fachkraft' },
    { field: 'minHelfer', ideal: false, label: 'Minimum Helfer' },
    { field: 'idealFachkraft', ideal: true, label: 'Besser Fachkraft' },
    { field: 'idealHelfer', ideal: true, label: 'Besser Helfer' },
  ];

  /** The day whose list is shown. */
  protected readonly date = signal(todayIso());
  protected readonly list = httpResource<StaffingList>(() => ({ url: this.url, params: { date: this.date() } }));
  private readonly lines = computed(() => this.list.value()?.requirements ?? []);
  /** "Gültig ab 01.12.2026 bis 31.12.2026"; '' = nothing saved for the day */
  protected readonly period = computed(() => (this.list.value() ? periodText(this.list.value()!) : ''));
  /** "Gültig ab" of the next save; suggested: the 1st of next month. */
  protected readonly validFrom = signal(firstOfNextMonth(todayIso()));
  protected readonly validFromError = signal('');
  protected readonly buildings = httpResource<Building[]>(() => ({
    url: `${this.settings.apiUrl}/buildings`,
    params: { includeInactive: 'true' },
  }));
  protected readonly forbidden = computed(() => (this.list.error() as { status?: number })?.status === 403);

  protected readonly tables = computed(() => stationTables(this.buildings.value() ?? [], this.lines()));
  /** As saved on the server for the shown day. */
  private readonly saved = computed(() => toGrid(this.lines()));
  /** What the PDL is typing; starts again from the server after every load. */
  protected readonly draft = linkedSignal(() => this.saved());
  protected readonly dirty = computed(() => !sameGrid(this.draft(), this.saved()));

  /** The suggestion from the imports while its preview is open; null = closed. */
  protected readonly suggestion = signal<StaffingSuggestion | null>(null);
  protected readonly suggestionBusy = signal(false);
  protected readonly suggestionError = signal('');
  protected readonly suggestionText = computed(() => {
    const s = this.suggestion();
    return s ? suggestionText(s.months) : '';
  });
  protected readonly shiftLabel = (key: string) => STAFFING_SHIFTS.find((s) => s.key === key)?.label ?? key;

  protected readonly errors = signal<GridErrors>({});
  protected readonly serverError = signal('');
  protected readonly busy = signal(false);
  protected readonly notice = signal('');
  private noticeTimer?: ReturnType<typeof setTimeout>;

  protected key = rowKey;

  protected cell(key: string, field: CellField): string {
    return cellsOf(this.draft(), key)[field];
  }

  protected errorOf(key: string, field: CellField): string {
    return this.errors()[key]?.[field] ?? '';
  }

  protected setCell(key: string, field: CellField, event: Event): void {
    const value = (event.target as HTMLInputElement).value;
    this.draft.update((grid) => ({ ...grid, [key]: { ...cellsOf(grid, key), [field]: value } }));
  }

  protected setDate(event: Event): void {
    const value = (event.target as HTMLInputElement).value;
    if (value) this.date.set(value);
  }

  protected setValidFrom(event: Event): void {
    this.validFrom.set((event.target as HTMLInputElement).value);
    this.validFromError.set('');
  }

  protected async loadSuggestion(): Promise<void> {
    this.suggestionBusy.set(true);
    this.suggestionError.set('');
    try {
      this.suggestion.set(await firstValueFrom(this.http.get<StaffingSuggestion>(`${this.url}/suggestion`)));
    } catch {
      this.suggestion.set(null);
      this.suggestionError.set('Der Vorschlag konnte nicht geladen werden. Bitte erneut versuchen.');
    } finally {
      this.suggestionBusy.set(false);
    }
  }

  /** Puts the suggested numbers into "Alle Stationen zusammen"; saving stays the PDL's click. */
  protected takeSuggestion(): void {
    const s = this.suggestion();
    if (!s) return;
    this.draft.update((grid) => applySuggestion(grid, s.requirements));
    this.suggestion.set(null);
    this.showNotice('Vorschlag übernommen – bitte prüfen und mit „Gültig ab“ speichern');
  }

  protected closeSuggestion(): void {
    this.suggestion.set(null);
    this.suggestionError.set('');
  }

  protected discard(): void {
    this.draft.set(this.saved());
    this.errors.set({});
    this.serverError.set('');
    this.validFromError.set('');
  }

  protected async save(): Promise<void> {
    const errors = validateGrid(this.draft());
    const validFrom = this.validFrom();
    this.errors.set(errors);
    this.validFromError.set(validFrom ? '' : 'Gültig ab fehlt');
    this.serverError.set('');
    if (Object.keys(errors).length > 0 || !validFrom) {
      this.serverError.set('Bitte die markierten Felder prüfen.');
      return;
    }
    const body: StaffingSave = { validFrom, requirements: toLines(this.draft(), this.tables()) };
    this.busy.set(true);
    try {
      await firstValueFrom(this.http.put<StaffingList>(this.url, body));
      // show the list just saved: it starts on validFrom
      if (this.date() === validFrom) this.list.reload();
      else this.date.set(validFrom);
      this.showNotice(`Besetzung ab ${germanDate(validFrom)} gespeichert`);
    } catch (error) {
      this.errors.set(serverGridErrors(error, body.requirements));
      const atDate = validFromError(error);
      this.validFromError.set(atDate);
      // a 409 is only about the date: its text stands at "Gültig ab", the bar only points there
      this.serverError.set(atDate && fieldErrors(error).length === 0 ? 'Bitte „Gültig ab“ prüfen.' : errorMessage(error));
    } finally {
      this.busy.set(false);
    }
  }

  private showNotice(message: string): void {
    this.notice.set(message);
    clearTimeout(this.noticeTimer);
    this.noticeTimer = setTimeout(() => this.notice.set(''), 4000);
  }
}

/** Maps backend field errors like "requirements[2].minHelfer" back to the table cell that was sent. */
export function serverGridErrors(error: unknown, sent: StaffingLine[]): GridErrors {
  const out: GridErrors = {};
  for (const { field, message } of fieldErrors(error)) {
    const m = /^requirements\[(\d+)\]\.(\w+)$/.exec(field);
    const line = m ? sent[Number(m[1])] : undefined;
    if (!line || !(CELL_FIELDS as string[]).includes(m![2])) continue;
    const key = rowKey(line.buildingId, line.category);
    out[key] = { ...out[key], [m![2] as CellField]: message };
  }
  return out;
}

