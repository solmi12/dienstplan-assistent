import { HttpClient, httpResource } from '@angular/common/http';
import { Component, computed, effect, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { firstValueFrom } from 'rxjs';
import { CurrentUser } from '../auth/current-user';
import { Building } from '../employees/employee';
import { monthLabel } from '../import/import-preview';
import { ViolationList } from '../rulecheck/violation-list';
import { Names, RuleCheckResult } from '../rulecheck/violations';
import { Schedule, ScheduleSummary, scheduleRows, stationsOf } from '../schedule/schedule';
import { APP_SETTINGS } from '../settings';
import { errorMessage } from '../shiftcodes/shift-code-api';
import { MonthGrid } from './month-grid';
import { gridDay, monthDays } from './month-grid-model';
import { checkRequest, countText, markViolations } from './plan-check';

/**
 * "Dienstplan" (M5 step 1): a saved month, read-only (GET /api/schedules, /api/schedules/{month}).
 * "Regeln prüfen" checks the month (POST /api/rule-check) and marks the cells: hard red, soft amber,
 * the message on hover / focus, the full list below. Nothing is changed or saved. PDL and WBL.
 */
@Component({
  selector: 'app-plan-page',
  imports: [MonthGrid, RouterLink, ViolationList],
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
  /** Station ids for the rule check (entries only carry the code) and station names for the list. */
  protected readonly buildings = httpResource<Building[]>(() => ({
    url: `${this.settings.apiUrl}/buildings`,
    params: { includeInactive: 'true' },
  }));
  protected readonly station = signal<string | null>(null);

  protected readonly check = signal<RuleCheckResult | null>(null);
  protected readonly checking = signal(false);
  protected readonly checkError = signal('');

  protected readonly monthLabel = monthLabel;
  protected readonly extra = ['Soll', 'Saldo VM', 'Ist', 'Saldo'];

  protected readonly current = computed(() => (this.schedule.hasValue() ? this.schedule.value() : null));
  protected readonly forbidden = computed(() => (this.months.error() as { status?: number })?.status === 403);
  /** The backend's German text (e.g. 404 "Für Dezember 2026 gibt es keinen Plan"). */
  protected readonly scheduleError = computed(() => {
    const e = this.schedule.error() as { error?: { detail?: string } } | undefined;
    return e ? (e.error?.detail ?? 'Der Plan konnte nicht geladen werden.') : '';
  });
  protected readonly monthOptions = computed(() =>
    (this.months.hasValue() ? this.months.value() : []).map((m) => m.month),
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
  /** Grid rows and days, with the rule-check marks once checked. */
  private readonly grid = computed(() => {
    const s = this.current();
    const rows = s ? scheduleRows(s, false, this.station()) : [];
    const c = this.check();
    return c ? markViolations(rows, this.plainDays(), c.violations) : { rows, days: this.plainDays() };
  });
  protected readonly rows = computed(() => this.grid().rows);
  protected readonly days = computed(() => this.grid().days);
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

  constructor() {
    // newest month first, as soon as the list is there
    effect(() => {
      const first = this.monthOptions()[0];
      if (!this.month() && first) this.month.set(first);
    });
  }

  protected setMonth(event: Event): void {
    this.month.set((event.target as HTMLSelectElement).value);
    this.station.set(null);
    this.resetCheck();
  }

  protected setStation(code: string | null): void {
    this.station.set(code);
  }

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
}
