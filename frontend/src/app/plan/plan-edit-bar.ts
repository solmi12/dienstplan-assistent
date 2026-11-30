import { HttpClient, HttpErrorResponse, httpResource } from '@angular/common/http';
import {
  Component,
  computed,
  effect,
  inject,
  input,
  output,
  signal,
  untracked,
} from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { Building } from '../employees/employee';
import { SchedulePerson } from '../schedule/schedule';
import { APP_SETTINGS } from '../settings';
import { ShiftCode } from '../shiftcodes/shift-code';
import { EditErrors, EntriesRequest, editErrors, needsStation, orderCodes } from './plan-edit';

const NO_ERRORS: EditErrors = { days: {}, general: [] };

/**
 * Action bar for the days the PDL selected in the plan: "<Name>: n Tage", a code (UR and WF first),
 * for care shifts a station, then "Eintragen" (PUT the code), "Leeren" (PUT null) or "Auswahl aufheben".
 * Emits the saved person row; problems stay at the bar, a day's problem also goes to `dayErrors`.
 * `createPlan` (month without a plan yet): "Eintragen" first opens the month (POST /api/schedules); 409 =
 * someone opened it meanwhile, which is fine, the entries are saved anyway. "Leeren" is off (nothing to clear).
 */
@Component({
  selector: 'app-plan-edit-bar',
  templateUrl: './plan-edit-bar.html',
  styleUrl: './plan-edit-bar.scss',
})
export class PlanEditBar {
  readonly month = input.required<string>();
  readonly person = input.required<SchedulePerson>();
  /** the selected days, sorted */
  readonly dates = input.required<string[]>();
  readonly buildings = input<Building[]>([]);
  /** The month has no plan yet: create it on the first "Eintragen". */
  readonly createPlan = input(false);
  readonly saved = output<SchedulePerson>();
  readonly dayErrors = output<Record<string, string>>();
  readonly cancel = output<void>();

  private readonly settings = inject(APP_SETTINGS);
  private readonly http = inject(HttpClient);

  /** Own signal, so the legend is loaded again only when the first day changes, not on every click. */
  private readonly firstDay = computed(() => this.dates()[0]);
  /** The legend valid on the first selected day. */
  protected readonly codes = httpResource<ShiftCode[]>(() => ({
    url: `${this.settings.apiUrl}/shift-codes`,
    params: { date: this.firstDay() },
  }));
  protected readonly options = computed(() =>
    orderCodes(this.codes.hasValue() ? this.codes.value() : []),
  );
  protected readonly codeId = signal('');
  /** '' = home station (the backend's default for care shifts) */
  protected readonly stationId = signal('');
  protected readonly chosen = computed(
    () => this.options().find((c) => c.id === this.codeId()) ?? null,
  );
  protected readonly showStation = computed(() => needsStation(this.chosen()));
  protected readonly stations = computed(() => this.buildings().filter((b) => b.active));
  protected readonly busy = signal(false);
  protected readonly errors = signal<EditErrors>(NO_ERRORS);
  protected readonly errorDays = computed(() => Object.keys(this.errors().days).sort());

  protected readonly title = computed(() => {
    const n = this.dates().length;
    return `${this.person().name}: ${n} ${n === 1 ? 'Tag' : 'Tage'}`;
  });

  constructor() {
    // another selection: old problems no longer apply
    effect(() => {
      this.dates();
      this.person();
      untracked(() => this.setErrors(NO_ERRORS));
    });
    // a code that is not in the legend of the new first day cannot stay chosen
    effect(() => {
      const ids = this.options().map((c) => c.id);
      untracked(() => {
        if (this.codeId() && this.codes.hasValue() && !ids.includes(this.codeId()))
          this.codeId.set('');
      });
    });
  }

  protected setCode(event: Event): void {
    this.codeId.set((event.target as HTMLSelectElement).value);
  }

  protected setStation(event: Event): void {
    this.stationId.set((event.target as HTMLSelectElement).value);
  }

  protected enter(): Promise<void> {
    return this.send(this.codeId() || null);
  }

  protected clear(): Promise<void> {
    return this.send(null);
  }

  private async send(shiftCodeId: string | null): Promise<void> {
    const dates = this.dates();
    const body: EntriesRequest = {
      employeeId: this.person().employeeId,
      dates,
      shiftCodeId,
      buildingId: shiftCodeId && this.showStation() && this.stationId() ? this.stationId() : null,
    };
    this.busy.set(true);
    this.setErrors(NO_ERRORS);
    try {
      if (shiftCodeId && this.createPlan()) await this.openMonth();
      const person = await firstValueFrom(
        this.http.put<SchedulePerson>(
          `${this.settings.apiUrl}/schedules/${this.month()}/entries`,
          body,
        ),
      );
      this.saved.emit(person);
    } catch (error) {
      this.setErrors(editErrors(error, dates));
    } finally {
      this.busy.set(false);
    }
  }

  /** POST /api/schedules {month}; 409 = the month has a plan already (opened meanwhile), go on. */
  private async openMonth(): Promise<void> {
    try {
      await firstValueFrom(
        this.http.post(`${this.settings.apiUrl}/schedules`, { month: this.month() }),
      );
    } catch (error) {
      if (!(error instanceof HttpErrorResponse && error.status === 409)) throw error;
    }
  }

  private setErrors(errors: EditErrors): void {
    this.errors.set(errors);
    this.dayErrors.emit(errors.days);
  }

  protected label(c: ShiftCode): string {
    return `${c.code} – ${c.label}`;
  }

  protected shortDay(date: string): string {
    return `${Number(date.slice(8, 10))}.${date.slice(5, 7)}.`;
  }
}
