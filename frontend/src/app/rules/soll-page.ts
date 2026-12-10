import { HttpClient, httpResource } from '@angular/common/http';
import { Component, computed, inject, linkedSignal, signal } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { CurrentUser } from '../auth/current-user';
import { fieldErrors } from '../employees/employee-api';
import { monthLabel } from '../import/import-preview';
import { APP_SETTINGS } from '../settings';
import { todayIso } from '../shiftcodes/shift-code';
import { errorMessage } from '../shiftcodes/shift-code-api';
import { germanDate } from './rule-setting-form-model';
import { RulesTabs } from './rules-tabs';
import {
  SOLL_PERIODS,
  SollConfirmed,
  SollCurrent,
  SollPeriod,
  SollSuggestion,
  confirmedOf,
  defaultValidFrom,
  hoursText,
  matchText,
  monthsText,
  preselect,
  suggestionOf,
} from './soll';

type PeriodErrors = { formula?: string; validFrom?: string; server?: string };

/**
 * "Soll-Stunden": how the app works out the Soll of months it plans itself (imported months keep the Soll as
 * read). Per period (contracts in Std./Woche or Std./Jahr) the confirmed formula, and what the imports say:
 * every formula with the number of person-months it gives exactly, the best one recommended, the misses
 * listed. The PDL picks a formula and "Gültig ab" and confirms (PUT /api/soll-formula/{period}); without a
 * confirmed formula Soll and Saldo of new months stay empty. The WBL only reads.
 */
@Component({
  selector: 'app-soll-page',
  imports: [RulesTabs],
  templateUrl: './soll-page.html',
  styleUrl: './soll-page.scss',
})
export class SollPage {
  private readonly settings = inject(APP_SETTINGS);
  private readonly http = inject(HttpClient);
  private readonly url = `${this.settings.apiUrl}/soll-formula`;
  protected readonly user = inject(CurrentUser);
  protected readonly periods = SOLL_PERIODS;
  private readonly today = todayIso();

  protected readonly current = httpResource<SollCurrent>(() => ({
    url: this.url,
    params: { date: this.today },
  }));
  protected readonly suggestion = httpResource<SollSuggestion>(() => `${this.url}/suggestion`);

  protected readonly loading = computed(
    () =>
      (this.current.isLoading() && !this.current.hasValue()) ||
      (this.suggestion.isLoading() && !this.suggestion.hasValue()),
  );
  protected readonly forbidden = computed(
    () => (this.current.error() as { status?: number } | undefined)?.status === 403,
  );
  protected readonly failed = computed(() => !!this.current.error() || !!this.suggestion.error());
  protected readonly months = computed(() =>
    this.suggestion.hasValue() ? this.suggestion.value().months : [],
  );
  protected readonly monthsText = computed(() => monthsText(this.months()));

  /** The PDL's choice per period, reset when the data is (re)loaded. */
  protected readonly choice = linkedSignal<Record<SollPeriod, string | null>>(() => ({
    WOCHE: preselect(this.confirmed('WOCHE'), this.periodSuggestion('WOCHE')),
    JAHR: preselect(this.confirmed('JAHR'), this.periodSuggestion('JAHR')),
  }));
  protected readonly validFrom = linkedSignal<Record<SollPeriod, string>>(() => ({
    WOCHE: defaultValidFrom(this.confirmed('WOCHE'), this.months(), this.today),
    JAHR: defaultValidFrom(this.confirmed('JAHR'), this.months(), this.today),
  }));
  protected readonly errors = signal<Partial<Record<SollPeriod, PeriodErrors>>>({});
  protected readonly busy = signal<SollPeriod | null>(null);
  protected readonly notice = signal('');
  private noticeTimer?: ReturnType<typeof setTimeout>;

  protected readonly matchText = matchText;
  protected readonly hoursText = hoursText;
  protected readonly monthLabel = monthLabel;
  protected readonly germanDate = germanDate;

  protected confirmed(period: SollPeriod): SollConfirmed | null {
    return confirmedOf(this.current.hasValue() ? this.current.value() : undefined, period);
  }

  protected periodSuggestion(period: SollPeriod) {
    return suggestionOf(this.suggestion.hasValue() ? this.suggestion.value() : undefined, period);
  }

  protected pick(period: SollPeriod, formula: string): void {
    this.choice.update((c) => ({ ...c, [period]: formula }));
    this.clearErrors(period);
  }

  protected setValidFrom(period: SollPeriod, event: Event): void {
    const value = (event.target as HTMLInputElement).value;
    this.validFrom.update((v) => ({ ...v, [period]: value }));
    this.clearErrors(period);
  }

  /** Same checks as the backend first, then PUT; field problems next to the field, others below. */
  protected async save(period: SollPeriod): Promise<void> {
    const formula = this.choice()[period];
    const validFrom = this.validFrom()[period];
    const e: PeriodErrors = {};
    if (!formula) e.formula = 'Bitte eine Formel wählen';
    if (!validFrom) e.validFrom = '„Gültig ab“ fehlt';
    this.errors.update((all) => ({ ...all, [period]: e }));
    if (Object.keys(e).length || this.busy()) return;
    this.busy.set(period);
    try {
      const saved = await firstValueFrom(
        this.http.put<SollConfirmed>(`${this.url}/${period}`, { formula, validFrom }),
      );
      this.current.reload();
      this.showNotice(
        `Soll-Formel (${period === 'WOCHE' ? 'Woche' : 'Jahr'}) ab ${germanDate(saved.validFrom)} gespeichert`,
      );
    } catch (error) {
      const fields = fieldErrors(error);
      const next: PeriodErrors = {};
      for (const f of fields) {
        if (f.field === 'formula' || f.field === 'validFrom') next[f.field] = f.message;
        else next.server = f.message;
      }
      if (!fields.length) next.server = errorMessage(error);
      this.errors.update((all) => ({ ...all, [period]: next }));
    } finally {
      this.busy.set(null);
    }
  }

  protected errorsOf(period: SollPeriod): PeriodErrors {
    return this.errors()[period] ?? {};
  }

  private clearErrors(period: SollPeriod): void {
    this.errors.update((all) => ({ ...all, [period]: {} }));
  }

  private showNotice(message: string): void {
    this.notice.set(message);
    clearTimeout(this.noticeTimer);
    this.noticeTimer = setTimeout(() => this.notice.set(''), 4000);
  }
}
