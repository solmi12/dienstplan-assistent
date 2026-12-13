import { Component, computed, effect, inject, input, signal, untracked } from '@angular/core';
import { shortDate } from '../plan/month-grid-model';
import { Schedule } from '../schedule/schedule';
import { ReplacementAnswer, ReplacementApi, SearchErrors, careDays, searchErrors } from './replacement';
import { ReplacementResultView } from './replacement-result';

/**
 * "Ersatz finden" for the picked shift: the PDL may add more days the person is away (her other care
 * shifts this month), then asks POST /api/replacements. Shows one block per day. Read-only: nothing is
 * saved; taking over a suggestion comes with the plan view (M5).
 */
const NO_ERRORS: SearchErrors = { days: {}, general: [] };

@Component({
  selector: 'app-replacement-search',
  imports: [ReplacementResultView],
  template: `
    @if (days().length > 1) {
      <fieldset class="days">
        <legend>Abwesend an</legend>
        @for (d of days(); track d) {
          <label class="day" [class.on]="chosen().includes(d)" [class.invalid]="!!dayError(d)">
            <input
              type="checkbox"
              [checked]="chosen().includes(d)"
              (change)="toggle(d, $event)"
              [attr.aria-invalid]="!!dayError(d)"
            />
            {{ shortDate(d) }}
          </label>
        }
      </fieldset>
    }
    <div class="go">
      <button
        type="button"
        class="btn primary"
        [disabled]="busy() || chosen().length === 0"
        (click)="find()"
      >
        {{ busy() ? 'Sucht …' : 'Ersatz finden' }}
        @if (chosen().length > 1) {
          ({{ chosen().length }} Tage)
        }
      </button>
      <span class="note">Nur ein Vorschlag, es wird nichts gespeichert.</span>
    </div>
    @if (hasErrors()) {
      <ul class="errors" role="alert">
        @for (m of errors().general; track m) {
          <li class="error">{{ m }}</li>
        }
        @for (d of errorDays(); track d) {
          <li class="error">{{ shortDate(d) }}: {{ errors().days[d] }}</li>
        }
      </ul>
    }
    @if (answer(); as a) {
      <div class="results" aria-live="polite">
        @for (r of a.results; track r.date) {
          <app-replacement-result [result]="r" />
        }
      </div>
      <p class="note">
        Übernehmen kommt mit der Planansicht. Bis dahin tragen Sie die Vertretung in Ihrem bisherigen Dienstplanprogramm ein.
      </p>
    }
  `,
  styleUrl: './replacement-search.scss',
})
export class ReplacementSearch {
  readonly schedule = input.required<Schedule>();
  readonly employeeId = input.required<string>();
  /** the picked day */
  readonly date = input.required<string>();

  private readonly api = inject(ReplacementApi);
  protected readonly shortDate = shortDate;
  protected readonly chosen = signal<string[]>([]);
  protected readonly busy = signal(false);
  protected readonly errors = signal<SearchErrors>(NO_ERRORS);
  protected readonly errorDays = computed(() => Object.keys(this.errors().days).sort());
  protected readonly hasErrors = computed(
    () => this.errors().general.length > 0 || this.errorDays().length > 0,
  );
  protected readonly answer = signal<ReplacementAnswer | null>(null);
  /** Days that can be added: the person's care shifts this month. */
  protected readonly days = computed(() => careDays(this.schedule(), this.employeeId()));

  constructor() {
    // a new pick starts fresh with only that day
    effect(() => {
      const date = this.date();
      this.employeeId();
      untracked(() => {
        this.chosen.set([date]);
        this.answer.set(null);
        this.errors.set(NO_ERRORS);
      });
    });
  }

  protected dayError(date: string): string {
    return this.errors().days[date] ?? '';
  }

  protected toggle(date: string, event: Event): void {
    const on = (event.target as HTMLInputElement).checked;
    this.chosen.update((list) => (on ? [...list, date].sort() : list.filter((d) => d !== date)));
  }

  protected async find(): Promise<void> {
    const dates = this.chosen();
    this.busy.set(true);
    this.errors.set(NO_ERRORS);
    this.answer.set(null);
    try {
      this.answer.set(await this.api.find({ absentEmployeeId: this.employeeId(), dates }));
    } catch (error) {
      // 400 "dates[i]" -> at that day; "absentEmployeeId" / "dates" / 403 -> at the selection
      this.errors.set(searchErrors(error, dates));
    } finally {
      this.busy.set(false);
    }
  }
}
