import { httpResource } from '@angular/common/http';
import { Component, computed, effect, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { CurrentUser } from '../auth/current-user';
import { monthLabel } from '../import/import-preview';
import { MonthGrid } from '../plan/month-grid';
import { GridPick, gridDay, monthDays, shortDate } from '../plan/month-grid-model';
import {
  Schedule,
  ScheduleSummary,
  entriesAt,
  scheduleRows,
  stationsOf,
  timesOf,
} from '../schedule/schedule';
import { APP_SETTINGS } from '../settings';

/**
 * "Ersatz finden" (M4). Step 1: pick an imported month, see it read-only, click a care shift.
 * Step 2 (replacement API, not built yet): "Ersatz finden" for the picked shift -> ranked list with reasons.
 * PDL and WBL see the month; only the PDL gets the "Ersatz finden" button.
 */
@Component({
  selector: 'app-replacement-page',
  imports: [MonthGrid, RouterLink],
  templateUrl: './replacement-page.html',
  styleUrl: './replacement-page.scss',
})
export class ReplacementPage {
  private readonly settings = inject(APP_SETTINGS);
  protected readonly user = inject(CurrentUser);

  protected readonly months = httpResource<ScheduleSummary[]>(
    () => `${this.settings.apiUrl}/schedules`,
  );
  /** The chosen month; '' = the newest one, once the list is there. */
  protected readonly month = signal('');
  protected readonly schedule = httpResource<Schedule>(() =>
    this.month() ? `${this.settings.apiUrl}/schedules/${this.month()}` : undefined,
  );
  protected readonly station = signal<string | null>(null);
  protected readonly picked = signal<GridPick | null>(null);
  /** Set by "Ersatz finden" until step 2 exists. */
  protected readonly comingSoon = signal(false);

  protected readonly monthLabel = monthLabel;
  protected readonly shortDate = shortDate;
  protected readonly timesOf = timesOf;
  protected readonly extra = ['Soll', 'Saldo VM', 'Ist', 'Saldo'];

  private readonly list = computed(() => (this.months.hasValue() ? this.months.value() : []));
  private readonly current = computed(() =>
    this.schedule.hasValue() ? this.schedule.value() : null,
  );
  protected readonly forbidden = computed(
    () => (this.months.error() as { status?: number })?.status === 403,
  );
  /** The backend's German text (e.g. 404 "Für Dezember 2026 gibt es keinen Plan"). */
  protected readonly scheduleError = computed(() => {
    const e = this.schedule.error() as { error?: { detail?: string } } | undefined;
    return e ? (e.error?.detail ?? 'Der Plan konnte nicht geladen werden.') : '';
  });
  protected readonly monthOptions = computed(() => this.list().map((m) => m.month));
  protected readonly stations = computed(() => {
    const s = this.current();
    return s ? stationsOf(s) : [];
  });
  protected readonly days = computed(() => {
    const s = this.current();
    if (!s) return [];
    // holidays are not part of this answer yet, so none are shaded
    return s.days.length ? s.days.map((d) => gridDay(d, [])) : monthDays(s.month, []);
  });
  protected readonly rows = computed(() => {
    const s = this.current();
    return s ? scheduleRows(s, true, this.station()) : [];
  });
  /** What the PDL clicked: person, day and the shift(s) of that day. */
  protected readonly detail = computed(() => {
    const s = this.current();
    const p = this.picked();
    if (!s || !p) return null;
    const { person, entries } = entriesAt(s, p.rowId, p.date);
    return person ? { person, date: p.date, entries } : null;
  });

  constructor() {
    // newest month first, as soon as the list is there
    effect(() => {
      const first = this.monthOptions()[0];
      if (!this.month() && first) this.month.set(first);
    });
  }

  protected setMonth(event: Event): void {
    this.month.set((event.target as HTMLSelectElement).value);
    this.picked.set(null);
    this.comingSoon.set(false);
  }

  protected setStation(code: string | null): void {
    this.station.set(code);
  }

  protected onPick(pick: GridPick): void {
    this.picked.set(pick);
    this.comingSoon.set(false);
  }

  protected close(): void {
    this.picked.set(null);
    this.comingSoon.set(false);
  }

  /** Hook for step 2: ask the replacement API for ranked candidates for the picked shift. */
  protected findReplacement(): void {
    this.comingSoon.set(true);
  }
}
