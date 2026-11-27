import { HttpClient, httpResource } from '@angular/common/http';
import { NgTemplateOutlet } from '@angular/common';
import { Component, computed, effect, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { firstValueFrom } from 'rxjs';
import { CurrentUser } from '../auth/current-user';
import { Building } from '../employees/employee';
import { fieldErrors } from '../employees/employee-api';
import { monthLabel } from '../import/import-preview';
import { ViolationList } from '../rulecheck/violation-list';
import { Names, RuleCheckResult } from '../rulecheck/violations';
import { Schedule, SchedulePerson, ScheduleSummary, scheduleRows, stationsOf } from '../schedule/schedule';
import { APP_SETTINGS } from '../settings';
import { todayIso } from '../shiftcodes/shift-code';
import { errorMessage } from '../shiftcodes/shift-code-api';
import { MonthGrid } from './month-grid';
import { GridSelection, gridDay, monthDays } from './month-grid-model';
import { checkRequest, countText, markViolations } from './plan-check';
import { PlanEditBar } from './plan-edit-bar';
import { matchesName, replacePerson, suggestMonth } from './plan-edit';

/**
 * "Dienstplan" (M5): a saved month (GET /api/schedules, /api/schedules/{month}).
 * - "Regeln prüfen" (imported months only) checks the month (POST /api/rule-check) and marks the cells:
 *   hard red, soft amber, the message on hover / focus, the full list below.
 * - The PDL edits: select days of one person in the grid, pick a code, "Eintragen" / "Leeren"
 *   (PUT /api/schedules/{month}/entries). "Monat anlegen" opens a new month for planning
 *   (POST /api/schedules, status PLANNING: all active employees, no rule check until a plan is made).
 * The WBL sees everything read-only.
 */
@Component({
  selector: 'app-plan-page',
  imports: [MonthGrid, NgTemplateOutlet, RouterLink, ViolationList, PlanEditBar],
  templateUrl: './plan-page.html',
  styleUrl: './plan-page.scss',
})
export class PlanPage {
  private readonly settings = inject(APP_SETTINGS);
  private readonly http = inject(HttpClient);
  protected readonly user = inject(CurrentUser);

  protected readonly months = httpResource<ScheduleSummary[]>(() => `${this.settings.apiUrl}/schedules`);
  /** The chosen month; '' = the newest one, once the list is there. */
  protected readonly month = signal('');
  protected readonly schedule = httpResource<Schedule>(() =>
    this.month() ? `${this.settings.apiUrl}/schedules/${this.month()}` : undefined,
  );
  /** Station ids for the rule check (entries only carry the code), names for the list, the edit bar. */
  protected readonly buildings = httpResource<Building[]>(() => ({
    url: `${this.settings.apiUrl}/buildings`,
    params: { includeInactive: 'true' },
  }));
  protected readonly station = signal<string | null>(null);
  protected readonly nameQuery = signal('');

  protected readonly check = signal<RuleCheckResult | null>(null);
  protected readonly checking = signal(false);
  protected readonly checkError = signal('');

  /** Editing (PDL): the selected days of one person, and problems of single days from the last save. */
  protected readonly selection = signal<GridSelection | null>(null);
  private readonly dayErrors = signal<Record<string, string>>({});
  protected readonly notice = signal('');
  private noticeTimer?: ReturnType<typeof setTimeout>;

  /** "Monat anlegen" */
  protected readonly creating = signal(false);
  protected readonly newMonth = signal('');
  protected readonly createError = signal('');
  protected readonly createBusy = signal(false);

  protected readonly monthLabel = monthLabel;
  private readonly balanceColumns = ['Soll', 'Saldo VM', 'Ist', 'Saldo'];

  protected readonly current = computed(() => (this.schedule.hasValue() ? this.schedule.value() : null));
  /** A month opened in the app for planning: only days and names, no balance, no rule check yet. */
  protected readonly planning = computed(() => this.current()?.status === 'PLANNING');
  protected readonly canEdit = computed(() => this.user.isPdl());
  protected readonly extra = computed(() => (this.planning() ? [] : this.balanceColumns));
  protected readonly forbidden = computed(() => (this.months.error() as { status?: number })?.status === 403);
  /** The backend's German text (e.g. 404 "Für Dezember 2026 gibt es keinen Plan"). */
  protected readonly scheduleError = computed(() => {
    const e = this.schedule.error() as { error?: { detail?: string } } | undefined;
    return e ? (e.error?.detail ?? 'Der Plan konnte nicht geladen werden.') : '';
  });
  private readonly summaries = computed(() => (this.months.hasValue() ? this.months.value() : []));
  protected readonly monthOptions = computed(() =>
    this.summaries().map((m) => ({ month: m.month, planning: m.status === 'PLANNING' })),
  );
  protected readonly stations = computed(() => {
    const s = this.current();
    return s ? stationsOf(s) : [];
  });
  private readonly plainDays = computed(() => {
    const s = this.current();
    if (!s) return [];
    // holidays are not part of this answer yet, so none are shaded
    return s.days.length ? s.days.map((d) => gridDay(d, [])) : monthDays(s.month, []);
  });
  /** Grid rows and days: station and name filter, rule-check marks, problems of the last save. */
  private readonly grid = computed(() => {
    const s = this.current();
    const query = this.nameQuery().trim();
    let rows = s ? scheduleRows(s, false, this.station()) : [];
    if (query) rows = rows.filter((r) => matchesName(r.name, query));
    if (this.planning()) rows = rows.map((r) => ({ ...r, extra: undefined }));
    const c = this.check();
    const marked = c ? markViolations(rows, this.plainDays(), c.violations) : { rows, days: this.plainDays() };
    const sel = this.selection();
    const problems = this.dayErrors();
    if (sel && Object.keys(problems).length) {
      marked.rows = marked.rows.map((r) => {
        if (r.id !== sel.rowId) return r;
        const cells = new Map(r.cells);
        for (const [date, text] of Object.entries(problems)) {
          cells.set(date, { ...(cells.get(date) ?? { code: null, marks: [] }), flag: text });
        }
        return { ...r, cells };
      });
    }
    return marked;
  });
  protected readonly rows = computed(() => this.grid().rows);
  protected readonly days = computed(() => this.grid().days);
  protected readonly hiddenByFilter = computed(() => {
    const s = this.current();
    return !!s && this.rows().length === 0 && scheduleRows(s, false, this.station()).length > 0;
  });
  /** The person whose days are selected (for the edit bar). */
  protected readonly selectedPerson = computed((): SchedulePerson | null => {
    const sel = this.selection();
    return sel ? (this.current()?.people.find((p) => p.employeeId === sel.rowId) ?? null) : null;
  });
  protected readonly summary = computed(() => {
    const c = this.check();
    return c ? countText(c.hardCount, c.softCount) : '';
  });
  protected readonly names = computed(
    (): Names => ({
      people: new Map((this.current()?.people ?? []).map((p) => [p.employeeId, p.name])),
      stations: new Map(
        (this.buildings.hasValue() ? this.buildings.value() : []).map((b) => [b.id, `${b.name} (${b.code})`]),
      ),
    }),
  );
  protected readonly activeBuildings = computed(() => (this.buildings.hasValue() ? this.buildings.value() : []));

  constructor() {
    // newest month first, as soon as the list is there
    effect(() => {
      const first = this.monthOptions()[0]?.month;
      if (!this.month() && first) this.month.set(first);
    });
  }

  protected setMonth(event: Event): void {
    this.showMonth((event.target as HTMLSelectElement).value);
  }

  private showMonth(month: string): void {
    this.month.set(month);
    this.station.set(null);
    this.clearSelection();
    this.resetCheck();
  }

  protected setStation(code: string | null): void {
    this.station.set(code);
  }

  protected setQuery(event: Event): void {
    this.nameQuery.set((event.target as HTMLInputElement).value);
  }

  // --- editing

  protected onSelection(sel: GridSelection | null): void {
    this.selection.set(sel);
    this.dayErrors.set({});
  }

  protected clearSelection(): void {
    this.selection.set(null);
    this.dayErrors.set({});
  }

  protected onDayErrors(errors: Record<string, string>): void {
    this.dayErrors.set(errors);
  }

  /** The saved person row replaces the old one; an old rule-check result no longer fits. */
  protected onSaved(person: SchedulePerson): void {
    const s = this.current();
    if (s) this.schedule.set(replacePerson(s, person));
    const n = this.selection()?.dates.length ?? 0;
    this.clearSelection();
    if (this.check()) this.resetCheck();
    this.showNotice(`${person.name}: ${n} ${n === 1 ? 'Tag' : 'Tage'} gespeichert`);
  }

  // --- "Monat anlegen"

  protected openCreate(): void {
    this.newMonth.set(suggestMonth(todayIso(), this.summaries()));
    this.createError.set('');
    this.creating.set(true);
  }

  protected setNewMonth(event: Event): void {
    this.newMonth.set((event.target as HTMLInputElement).value);
    this.createError.set('');
  }

  protected async createMonth(): Promise<void> {
    const month = this.newMonth();
    if (!month) {
      this.createError.set('Monat fehlt');
      return;
    }
    this.createBusy.set(true);
    this.createError.set('');
    try {
      await firstValueFrom(this.http.post<Schedule>(`${this.settings.apiUrl}/schedules`, { month }));
      this.creating.set(false);
      this.months.reload();
      this.showMonth(month);
      this.showNotice(`${monthLabel(month)} angelegt`);
    } catch (error) {
      // 409 "Für März 2027 gibt es schon einen Plan", 400 field "month"
      const field = fieldErrors(error).find((f) => f.field === 'month');
      this.createError.set(field?.message ?? errorMessage(error));
    } finally {
      this.createBusy.set(false);
    }
  }

  // --- rule check (imported months)

  protected async runCheck(): Promise<void> {
    const s = this.current();
    if (!s) return;
    this.checking.set(true);
    this.checkError.set('');
    try {
      const buildings = this.buildings.hasValue() ? this.buildings.value() : [];
      const body = checkRequest(s, buildings);
      this.check.set(await firstValueFrom(this.http.post<RuleCheckResult>(`${this.settings.apiUrl}/rule-check`, body)));
    } catch (error) {
      this.check.set(null);
      const text = errorMessage(error);
      this.checkError.set(
        text.startsWith('Speichern') ? 'Die Regelprüfung hat nicht geklappt. Bitte erneut versuchen.' : text,
      );
    } finally {
      this.checking.set(false);
    }
  }

  private resetCheck(): void {
    this.check.set(null);
    this.checkError.set('');
  }

  private showNotice(message: string): void {
    this.notice.set(message);
    clearTimeout(this.noticeTimer);
    this.noticeTimer = setTimeout(() => this.notice.set(''), 4000);
  }
}
