import { HttpClient, HttpErrorResponse, httpResource } from '@angular/common/http';
import { Component, computed, effect, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { firstValueFrom } from 'rxjs';
import { CurrentUser } from '../auth/current-user';
import { Building, Employee } from '../employees/employee';
import { monthLabel } from '../import/import-preview';
import { ViolationList } from '../rulecheck/violation-list';
import { Names, RuleCheckResult } from '../rulecheck/violations';
import {
  Schedule,
  SchedulePerson,
  ScheduleSummary,
  scheduleRows,
  stationsOf,
} from '../schedule/schedule';
import { APP_SETTINGS } from '../settings';
import { todayIso } from '../shiftcodes/shift-code';
import { errorMessage } from '../shiftcodes/shift-code-api';
import { MonthGrid } from './month-grid';
import { GridSelection, StationChoice, StationPick, gridDay, monthDays } from './month-grid-model';
import { checkRequest, markViolations, resultText } from './plan-check';
import { PlanEditBar } from './plan-edit-bar';
import { MonthPicker } from './month-picker';
import { emptyPlan, matchesName, monthMarks, replacePerson } from './plan-edit';
import { ExportFormat, downloadErrorMessage, exportFileName, saveFile } from './download';
import { StaffingCountAnswer, counterRows } from './staffing-count';
import {
  GenerateJob,
  Suggestion,
  markSuggested,
  openSlotText,
  scoreText,
  variantsOf,
  wishesText,
  withSuggestion,
} from './suggestion';

/**
 * "Dienstplan" (M5): any month and year from the picker (GET /api/schedules marks the months with a plan,
 * GET /api/schedules/{month} loads one).
 * - "Regeln prüfen" (imported months only) checks the month (POST /api/rule-check) and marks the cells:
 *   hard red, soft amber, the message on hover / focus, the full list below.
 * - The PDL edits: select days of one person in the grid, pick a code, "Eintragen" / "Leeren"
 *   (PUT /api/schedules/{month}/entries).
 * - A month without a plan shows the PDL everyone active in that month (GET /api/employees?month=), days only, no rule
 *   check. Its plan (status PLANNING) is created on the first "Eintragen" (see PlanEditBar).
 * - Station column: every row shows the home station next to the name ("–" when none); the PDL clicks it
 *   and picks one (PUT /api/employees/{id}/home-station). Read-only for the WBL and in a suggestion.
 * - "Plan vorschlagen" (PDL, M6): POST /api/schedules/{month}/generate-job starts it in the background, then
 *   GET .../generate-job every second shows "Vorschlag N von 3" and the percent until DONE / FAILED (a
 *   job still running for the month is taken up again; a month without a plan is opened first, 409 = already open). Up to three variants (tabs, 1 = best); the chosen
 *   one is shown on top of the plan: the PDL's entries as always, the planner's shifts tinted ("Vom
 *   Vorschlag"), its rule check marked, places it could not fill listed as "Offen". No editing meanwhile;
 *   "Verwerfen" leaves it, "Übernehmen" (POST .../suggestion/accept?variant=) puts its shifts into the plan
 *   (409 = the plan changed meanwhile: the backend's text is shown, nothing changed).
 * - "Excel" / "PDF" (PDL + WBL): GET /api/schedules/{month}/export?format=&variant= downloads the plan, or
 *   the variant shown.
 * The WBL sees everything read-only.
 */
@Component({
  selector: 'app-plan-page',
  imports: [MonthGrid, MonthPicker, RouterLink, ViolationList, PlanEditBar],
  templateUrl: './plan-page.html',
  styleUrl: './plan-page.scss',
})
export class PlanPage {
  private readonly settings = inject(APP_SETTINGS);
  private readonly http = inject(HttpClient);
  protected readonly user = inject(CurrentUser);

  protected readonly months = httpResource<ScheduleSummary[]>(
    () => `${this.settings.apiUrl}/schedules`,
  );
  /** The chosen month; '' = the newest one with a plan (or this month), once the list is there. */
  protected readonly month = signal('');
  protected readonly thisMonth = todayIso().slice(0, 7);
  private readonly summaries = computed(() => (this.months.hasValue() ? this.months.value() : []));
  protected readonly marks = computed(() => monthMarks(this.summaries()));
  /** The chosen month has a plan (imported or in planning). */
  protected readonly hasPlan = computed(() => !!this.marks()[this.month()]);
  protected readonly schedule = httpResource<Schedule>(() =>
    this.month() && this.hasPlan()
      ? `${this.settings.apiUrl}/schedules/${this.month()}`
      : undefined,
  );
  /** Everyone active on at least one day of the month, only for an editor's view of a month without a plan. */
  protected readonly employees = httpResource<Employee[]>(() =>
    this.month() && this.months.hasValue() && !this.hasPlan() && this.user.canEditPlan()
      ? { url: `${this.settings.apiUrl}/employees`, params: { month: this.month() } }
      : undefined,
  );
  /** Entries made in a month without a plan, shown until the month's plan is loaded from the server. */
  private readonly localPlan = signal<Schedule | null>(null);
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

  /** Plan suggestion (M6): the last one of this month; while generating the job's progress. */
  protected readonly suggestion = signal<Suggestion | null>(null);
  protected readonly generating = signal(false);
  protected readonly job = signal<GenerateJob | null>(null);
  /** How long to wait between two progress questions (tests set 0). */
  pollMs = 1000;
  protected readonly generateError = signal('');
  /** The variant shown (1-3). */
  protected readonly variantNo = signal(1);
  protected readonly accepting = signal(false);
  protected readonly acceptError = signal('');
  /** "xlsx" / "pdf" while a download runs. */
  protected readonly downloading = signal<ExportFormat | null>(null);
  protected readonly downloadError = signal('');

  protected readonly monthLabel = monthLabel;
  protected readonly openSlotText = openSlotText;
  private readonly balanceColumns = ['Soll', 'Saldo VM', 'Ist', 'Saldo'];

  /** A month without a plan, as the PDL sees it: every active employee, no entries. */
  private readonly empty = computed(() =>
    !this.hasPlan() && this.employees.hasValue() && this.buildings.hasValue()
      ? emptyPlan(this.month(), this.employees.value(), this.buildings.value())
      : null,
  );
  protected readonly current = computed((): Schedule | null => {
    if (this.schedule.hasValue()) return this.schedule.value();
    const local = this.localPlan();
    if (local?.month === this.month()) return local;
    return this.empty();
  });
  /** The month has no plan on the server yet (the first "Eintragen" creates it). */
  protected readonly noPlanYet = computed(() => !this.hasPlan() && !this.localPlan());
  /** A month opened in the app for planning: only days and names, no balance, no rule check yet. */
  protected readonly planning = computed(() => this.current()?.status === 'PLANNING');
  /** Entries and opening months: PDL, or a WBL with "Plan bearbeiten". Plan suggestions stay with the PDL. */
  protected readonly canEdit = computed(() => this.user.canEditPlan());
  /** The variants of this month's suggestion, best first (none = no suggestion, or another month's). */
  protected readonly variants = computed(() => {
    const sug = this.suggestion();
    return sug && sug.month === this.month() ? variantsOf(sug) : [];
  });
  /** The variant shown on top of the plan (null = none). */
  protected readonly shownSuggestion = computed(() => {
    const all = this.variants();
    return all.find((v) => v.variant === this.variantNo()) ?? all[0] ?? null;
  });
  /** The PDL's own "Regeln prüfen" result, only while no suggestion is shown. */
  protected readonly planCheck = computed(() => (this.shownSuggestion() ? null : this.check()));
  /** The plan is on the server, so it can be downloaded. */
  protected readonly canDownload = computed(() => this.schedule.hasValue());
  /** Selecting days and the edit bar: PDL, not while a suggestion is shown or computed. */
  protected readonly editing = computed(
    () => this.canEdit() && !this.shownSuggestion() && !this.generating(),
  );
  /** The suggestion's rule check, else the PDL's own "Regeln prüfen". */
  protected readonly activeCheck = computed(
    () => this.shownSuggestion()?.ruleCheck ?? this.check(),
  );
  /** Someone's Soll / Saldo was calculated by the app (no import for the month). */
  protected readonly hasCalculated = computed(
    () => !!this.current()?.people.some((p) => p.balance?.calculated),
  );
  /**
   * Balance columns: not for a suggestion (its Ist / Saldo are in the download), nor for a month in planning
   * unless the app could calculate a balance there (confirmed Soll formula).
   */
  protected readonly extra = computed(() => {
    if (this.shownSuggestion()) return [];
    if (this.planning() && !this.current()?.people.some((p) => p.balance)) return [];
    return this.balanceColumns;
  });
  protected readonly wishesText = computed(() => {
    const s = this.shownSuggestion();
    return s ? wishesText(s) : '';
  });
  protected readonly scoreText = computed(() => {
    const s = this.shownSuggestion();
    return s ? scoreText(s.score) : '';
  });
  protected readonly forbidden = computed(
    () => (this.months.error() as { status?: number })?.status === 403,
  );
  /** The backend's German text (e.g. 404 "Für Dezember 2026 gibt es keinen Plan"). */
  protected readonly scheduleError = computed(() => {
    const e = this.schedule.error() as { error?: { detail?: string } } | undefined;
    return e ? (e.error?.detail ?? 'Der Plan konnte nicht geladen werden.') : '';
  });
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
  /** What the grid shows: the plan, with the suggestion's shifts on top while one is shown. */
  private readonly shownSchedule = computed(() => {
    const plan = this.current();
    const sug = this.shownSuggestion();
    return plan && sug ? withSuggestion(plan, sug) : plan;
  });
  /** Counter rows (staffing per day) for what the grid shows; counted by the backend like the rules. */
  protected readonly staffingCount = httpResource<StaffingCountAnswer>(() => {
    const s = this.shownSchedule();
    if (!s || !this.buildings.hasValue() || this.generating()) return undefined;
    return {
      url: `${this.settings.apiUrl}/rule-check/staffing-count`,
      method: 'POST',
      body: checkRequest(s, this.buildings.value()),
    };
  });
  protected readonly counters = computed(() =>
    this.staffingCount.hasValue() ? counterRows(this.staffingCount.value(), this.station()) : [],
  );
  /** Grid rows and days: station and name filter, rule-check marks, problems of the last save. */
  private readonly grid = computed(() => {
    const sug = this.shownSuggestion();
    const s = this.shownSchedule();
    const query = this.nameQuery().trim();
    let rows = s ? scheduleRows(s, false, this.station(), true) : [];
    if (query) rows = rows.filter((r) => matchesName(r.name, query));
    if (sug) rows = markSuggested(rows, sug);
    if (this.extra().length === 0) rows = rows.map((r) => ({ ...r, extra: undefined }));
    const c = this.activeCheck();
    const marked = c
      ? markViolations(rows, this.plainDays(), c.violations)
      : { rows, days: this.plainDays() };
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
    return c ? resultText(c.violations) : '';
  });
  protected readonly names = computed((): Names => ({
    people: new Map((this.current()?.people ?? []).map((p) => [p.employeeId, p.name])),
    stations: new Map(
      (this.buildings.hasValue() ? this.buildings.value() : []).map((b) => [
        b.id,
        `${b.name} (${b.code})`,
      ]),
    ),
  }));
  protected readonly activeBuildings = computed(() =>
    this.buildings.hasValue() ? this.buildings.value() : [],
  );
  /** Stations the PDL can pick as home station (active ones); null = read-only (WBL, suggestion). */
  protected readonly stationChoices = computed((): StationChoice[] | null =>
    this.editing() && this.buildings.hasValue()
      ? this.buildings
          .value()
          .filter((b) => b.active)
          .map((b) => ({ id: b.id, code: b.code, name: b.name }))
      : null,
  );
  protected readonly stationError = signal('');

  constructor() {
    // newest month first, as soon as the list is there
    effect(() => {
      if (this.month() || !this.months.hasValue()) return;
      this.month.set(this.summaries()[0]?.month ?? this.thisMonth);
    });
  }

  protected showMonth(month: string): void {
    this.month.set(month);
    this.localPlan.set(null);
    this.suggestion.set(null);
    this.generateError.set('');
    this.acceptError.set('');
    this.downloadError.set('');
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

  /** The saved person row replaces the old one; a shown rule check runs again at once (live check). */
  protected onSaved(person: SchedulePerson): void {
    const s = this.current();
    if (s && this.schedule.hasValue()) this.schedule.set(replacePerson(s, person));
    else if (s) {
      // the first entry created the month's plan: show it now, then load the plan (with anyone else's entries)
      this.localPlan.set(replacePerson(s, person));
      this.months.reload();
    }
    const n = this.selection()?.dates.length ?? 0;
    this.clearSelection();
    this.recheck();
    this.showNotice(`${person.name}: ${n} ${n === 1 ? 'Tag' : 'Tage'} gespeichert`);
  }

  // --- home station (station column)

  /** Saves the picked home station and shows it in the row (also in a month without a plan). */
  protected async onStationChange(pick: StationPick): Promise<void> {
    const person = this.current()?.people.find((p) => p.employeeId === pick.rowId);
    if (!person) return;
    this.stationError.set('');
    try {
      const saved = await firstValueFrom(
        this.http.put<Employee>(`${this.settings.apiUrl}/employees/${pick.rowId}/home-station`, {
          buildingId: pick.buildingId,
        }),
      );
      const code = this.activeBuildings().find((b) => b.id === saved.homeBuildingId)?.code ?? null;
      const withCode = (p: SchedulePerson) =>
        p.employeeId === pick.rowId ? { ...p, homeStationCode: code } : p;
      const s = this.current();
      if (s && this.schedule.hasValue()) {
        this.schedule.set({ ...s, people: s.people.map(withCode) });
      } else if (this.localPlan()) {
        this.localPlan.update((l) => (l ? { ...l, people: l.people.map(withCode) } : l));
      } else if (this.employees.hasValue()) {
        this.employees.set(this.employees.value().map((e) => (e.id === saved.id ? saved : e)));
      }
      this.recheck(); // "Nicht erlaubte Station" may have changed
      this.showNotice(`${person.name}: ${code ? `Stammstation ${code}` : 'keine Stammstation'}`);
    } catch (error) {
      this.stationError.set(
        `Stammstation von ${person.name} nicht gespeichert: ${errorMessage(error)}`,
      );
    }
  }

  // --- plan suggestion (M6 step 1)

  /**
   * "Plan vorschlagen": opens the month first if it has no plan (409 = someone did meanwhile, fine),
   * starts the background job and asks for its progress every second until it is done or failed.
   */
  protected async generate(): Promise<void> {
    const month = this.month();
    if (!month || this.generating()) return;
    this.clearSelection();
    this.resetCheck();
    this.generateError.set('');
    this.acceptError.set('');
    this.downloadError.set('');
    this.generating.set(true);
    this.job.set(null);
    const url = `${this.settings.apiUrl}/schedules/${month}/generate-job`;
    try {
      if (this.noPlanYet()) {
        await this.openMonth(month);
        // keep showing the names until the new plan is loaded
        const shown = this.current();
        if (shown) this.localPlan.set(shown);
        this.months.reload();
      }
      let job = await firstValueFrom(this.http.post<GenerateJob>(url, null));
      while (job.status === 'RUNNING' && this.month() === month) {
        this.job.set(job);
        await new Promise((done) => setTimeout(done, this.pollMs));
        job = await firstValueFrom(this.http.get<GenerateJob>(url));
      }
      if (this.month() !== month) return;
      if (job.status === 'DONE' && job.result) {
        this.variantNo.set(1);
        this.suggestion.set(job.result);
      } else if (job.status === 'FAILED') {
        this.generateError.set(job.error?.detail ?? 'Der Vorschlag konnte nicht berechnet werden');
      }
    } catch (error) {
      if (this.month() === month) this.generateError.set(errorMessage(error));
    } finally {
      this.job.set(null);
      this.generating.set(false);
    }
  }

  private async openMonth(month: string): Promise<void> {
    try {
      await firstValueFrom(this.http.post(`${this.settings.apiUrl}/schedules`, { month }));
    } catch (error) {
      if (!(error instanceof HttpErrorResponse && error.status === 409)) throw error;
    }
  }

  /** "Verwerfen": back to the plan as it is (nothing was changed in it). */
  protected discardSuggestion(): void {
    this.suggestion.set(null);
    this.acceptError.set('');
  }

  protected showVariant(variant: number): void {
    this.variantNo.set(variant);
    this.acceptError.set('');
  }

  /**
   * "Übernehmen": the variant's shifts go into the month's plan (the backend deletes all suggestions of the
   * month). 409 = the plan was changed after the suggestion: the text says to suggest again.
   */
  protected async acceptSuggestion(): Promise<void> {
    const sug = this.shownSuggestion();
    if (!sug || this.accepting()) return;
    const month = sug.month;
    const variant = sug.variant ?? 1;
    this.accepting.set(true);
    this.acceptError.set('');
    try {
      const result = await firstValueFrom(
        this.http.post<{ month: string; variant: number; accepted: number }>(
          `${this.settings.apiUrl}/schedules/${month}/suggestion/accept`,
          null,
          { params: { variant } },
        ),
      );
      if (this.month() !== month) return;
      this.suggestion.set(null);
      this.resetCheck();
      this.schedule.reload();
      this.months.reload();
      const n = result.accepted;
      this.showNotice(
        `Vorschlag ${variant} übernommen: ${n} ${n === 1 ? 'Schicht' : 'Schichten'} eingetragen`,
      );
    } catch (error) {
      if (this.month() === month) this.acceptError.set(errorMessage(error));
    } finally {
      this.accepting.set(false);
    }
  }

  // --- download (M7)

  /** The station picked in the filter, as a station of the home (null = the whole home is exported). */
  protected readonly exportStation = computed(() => {
    const code = this.station();
    if (!code || !this.buildings.hasValue()) return null;
    return this.buildings.value().find((b) => b.code.toLowerCase() === code.toLowerCase()) ?? null;
  });
  /** " AB" on the download buttons while a station is picked. */
  protected readonly exportSuffix = computed(() => {
    const s = this.exportStation();
    return s ? ` ${s.code}` : '';
  });

  /**
   * Downloads the plan (no variant) or a suggestion's variant as Excel or PDF; with a station picked in the
   * filter only that station's people, as on screen.
   */
  protected async download(format: ExportFormat, variant?: number): Promise<void> {
    const month = this.month();
    if (!month || this.downloading()) return;
    this.downloading.set(format);
    this.downloadError.set('');
    try {
      const params: Record<string, string> = { format };
      if (variant) params['variant'] = String(variant);
      const station = this.exportStation();
      if (station) params['station'] = station.id;
      const blob = await firstValueFrom(
        this.http.get(`${this.settings.apiUrl}/schedules/${month}/export`, {
          params,
          responseType: 'blob',
        }),
      );
      saveFile(blob, exportFileName(month, format, variant, station?.code));
    } catch (error) {
      this.downloadError.set(await downloadErrorMessage(error));
    } finally {
      this.downloading.set(null);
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
      this.check.set(
        await firstValueFrom(
          this.http.post<RuleCheckResult>(`${this.settings.apiUrl}/rule-check`, body),
        ),
      );
    } catch (error) {
      this.check.set(null);
      const text = errorMessage(error);
      this.checkError.set(
        text.startsWith('Speichern')
          ? 'Die Regelprüfung hat nicht geklappt. Bitte erneut versuchen.'
          : text,
      );
    } finally {
      this.checking.set(false);
    }
  }

  /** Live check: when a check result is shown, the change makes it run again on the new plan. */
  private recheck(): void {
    if (this.check() || this.checkError()) void this.runCheck();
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
