import {
  Component,
  ElementRef,
  OnInit,
  afterNextRender,
  computed,
  inject,
  input,
  output,
  signal,
  viewChild,
} from '@angular/core';
import { takeUntilDestroyed, toSignal } from '@angular/core/rxjs-interop';
import { FormBuilder, FormControl, ReactiveFormsModule } from '@angular/forms';
import { map } from 'rxjs';
import { CanOnly, Preference } from '../canonly/can-only';
import { CanOnlyEditor } from '../canonly/can-only-editor';
import { Icon } from '../shared/icon';
import { errorMessage } from '../shiftcodes/shift-code-api';
import { todayIso } from '../shiftcodes/shift-code';
import {
  Building,
  Employee,
  GROUP_LABELS,
  StaffGroup,
  activeDatesText,
  contractDates,
  contractHours,
  formatDate,
} from './employee';
import { EmployeeApi, dataExportFileName, fieldErrors } from './employee-api';
import { downloadErrorMessage, saveFile } from '../plan/download';
import {
  EmployeeFormValue,
  FormErrors,
  contractHint,
  datesChanged,
  formValueFrom,
  otherStationOptions,
  mapServerErrors,
  toActiveDatesRequest,
  toContractRequest,
  toRequest,
  validateContract,
  validateDates,
  validateForm,
  validatePerson,
} from './employee-form-model';

/**
 * Side panel for one person (PDL only). `employee` = null creates a new one (optionally with the first
 * contract and "Aktiv ab/bis"). For an existing person: change name, title, group and building; add a new
 * contract from a date; change "Aktiv ab/bis" (own button, PUT active-dates); deactivate (= "Aktiv bis"
 * today) or activate again (clears "Aktiv bis"). Emits `saved` with a short message after every change, `closed` on close.
 */
@Component({
  selector: 'app-employee-form',
  imports: [ReactiveFormsModule, Icon, CanOnlyEditor],
  templateUrl: './employee-form.html',
  styleUrl: '../shared/drawer-form.scss',
})
export class EmployeeForm implements OnInit {
  readonly employee = input<Employee | null>(null);
  readonly buildings = input<Building[]>([]);
  readonly saved = output<string>();
  readonly closed = output<void>();
  /** "Kann nur" of this person (null = none); changed right here, the form stays open. */
  readonly canOnly = input<CanOnly | null>(null);
  readonly canOnlyChanged = output<string>();
  /** "Lieber" of this person (null = none); not in the rule check, used by the planner. */
  readonly likes = input<Preference | null>(null);
  readonly likesChanged = output<string>();

  private readonly api = inject(EmployeeApi);
  private readonly dialog = viewChild.required<ElementRef<HTMLDialogElement>>('dialog');

  protected readonly groups = Object.entries(GROUP_LABELS) as [StaffGroup, string][];
  // A list value needs its own FormControl: FormBuilder would read an array as [value, validators].
  protected readonly form = inject(FormBuilder).nonNullable.group({
    ...formValueFrom(null, todayIso()),
    otherBuildings: new FormControl<string[]>([], { nonNullable: true }),
  });
  protected readonly errors = signal<FormErrors>({});
  protected readonly serverError = signal('');
  protected readonly busy = signal(false);
  protected readonly confirmDeactivate = signal(false);
  /** "Anonymisieren" asks once more ("Wirklich anonymisieren?"): it cannot be undone. */
  protected readonly confirmAnonymize = signal(false);

  private readonly value = toSignal(this.form.valueChanges.pipe(map(() => this.current())), {
    initialValue: formValueFrom(null, todayIso()),
  });
  protected readonly withContract = computed(() => this.value().withContract);
  /** "Arbeitet auch auf": active stations except the home station, plus chosen ones that are inactive now. */
  protected readonly otherOptions = computed(() =>
    otherStationOptions(this.buildings(), this.value().building, this.value().otherBuildings),
  );
  protected readonly noGroup = computed(() => !this.value().group);
  /** Active stations to choose from, plus the person's current one even if it is inactive now. */
  protected readonly stationOptions = computed(() => {
    const current = this.employee()?.homeBuildingId;
    return this.buildings().filter((b) => b.active || b.id === current);
  });
  /** The contract shown now (today's, or the next one if it starts later). */
  protected readonly contract = computed(() => this.employee()?.contract ?? null);
  protected readonly contractText = computed(() => {
    const c = this.contract();
    if (!c) return '';
    const dates = contractDates(c, todayIso()) || `seit ${formatDate(c.validFrom)}`;
    return `${c.name} · ${contractHours(c)} (${dates})`;
  });
  protected readonly hint = computed(() => contractHint(this.value(), this.contract()));
  protected readonly today = todayIso();
  /** "ab 01.02.2027", "bis 31.03.2027", "ausgeschieden am …" */
  protected readonly datesText = computed(() => {
    const e = this.employee();
    return e ? activeDatesText(e, this.today) : '';
  });
  /** Existing person: the dates in the form are not saved yet. */
  protected readonly datesDirty = computed(() => {
    const e = this.employee();
    return !!e && datesChanged(this.value(), e);
  });
  /** "Wieder aktivieren" only for someone who has left (not for someone who starts later). */
  protected readonly hasLeft = computed(() => {
    const e = this.employee();
    return !!e?.activeUntil && e.activeUntil < this.today;
  });

  constructor() {
    afterNextRender(() => this.dialog().nativeElement.showModal());
    // The home station is never also an "other" station (the backend drops it too).
    this.form.controls.building.valueChanges.pipe(takeUntilDestroyed()).subscribe((home) => {
      const others = this.form.controls.otherBuildings;
      if (others.value.includes(home)) others.setValue(others.value.filter((id) => id !== home));
    });
  }

  protected isOther(id: string): boolean {
    return this.value().otherBuildings.includes(id);
  }

  protected toggleOther(id: string, event: Event): void {
    const checked = (event.target as HTMLInputElement).checked;
    const others = this.form.controls.otherBuildings;
    others.setValue(checked ? [...others.value, id] : others.value.filter((x) => x !== id));
  }

  ngOnInit(): void {
    this.form.setValue(formValueFrom(this.employee(), todayIso()));
  }

  /** New person (with the first contract if entered), or name, title, group and building. */
  protected async save(): Promise<void> {
    if (this.employee()?.anonymized) return;
    const value = this.current();
    const original = this.employee();
    if (original && value.withContract) {
      // Enter in a contract field submits the whole form: never drop the new contract silently.
      this.serverError.set('Bitte den neuen Vertrag zuerst speichern oder verwerfen.');
      return;
    }
    if (original && this.datesDirty()) {
      this.serverError.set('Bitte „Aktiv ab / bis“ zuerst speichern oder verwerfen.');
      return;
    }
    const errors = original ? validatePerson(value) : validateForm(value);
    const request = toRequest(value, !original);
    await this.run(
      errors,
      () => (original ? this.api.update(original.id, request) : this.api.create(request)),
      `${request.name} gespeichert`,
    );
  }

  /** "Neuer Vertrag ab …": the previous contract ends the day before. */
  protected async saveContract(): Promise<void> {
    const original = this.employee();
    if (!original) return;
    const value = this.current();
    await this.run(
      validateContract(value, this.contract()),
      () => this.api.addContract(original.id, toContractRequest(value)),
      `Neuer Vertrag für ${original.name} ab ${formatDate(value.validFrom)} gespeichert`,
      true,
    );
  }

  /** "Aktiv ab / bis" of an existing person (PUT active-dates). */
  protected async saveDates(): Promise<void> {
    const e = this.employee();
    if (!e) return;
    const value = this.current();
    const until = value.activeUntil ? ` bis ${formatDate(value.activeUntil)}` : '';
    await this.run(
      validateDates(value),
      () => this.api.setActiveDates(e.id, toActiveDatesRequest(value)),
      `${e.name}: aktiv ab ${formatDate(value.activeFrom)}${until} gespeichert`,
    );
  }

  protected resetDates(): void {
    const e = this.employee();
    if (!e) return;
    this.form.patchValue({ activeFrom: e.activeFrom, activeUntil: e.activeUntil ?? '' });
    this.errors.set({});
    this.serverError.set('');
  }

  /**
   * "Deaktivieren" = "Aktiv bis" today, asks once more ("Wirklich deaktivieren?").
   * "Wieder aktivieren" (someone who has left) clears "Aktiv bis", right away.
   */
  /** True while the Datenauskunft is being downloaded. */
  protected readonly exporting = signal(false);

  /** Datenauskunft (GDPR Art. 15): downloads everything stored about this person; the form stays open. */
  protected async downloadData(): Promise<void> {
    const e = this.employee();
    if (!e || this.exporting()) return;
    this.exporting.set(true);
    this.serverError.set('');
    try {
      saveFile(await this.api.dataExport(e.id), dataExportFileName(e.name, todayIso()));
    } catch (error) {
      this.serverError.set(await downloadErrorMessage(error));
    } finally {
      this.exporting.set(false);
    }
  }

  /** GDPR Art. 17 for someone who has left; second click does it. */
  protected async anonymize(): Promise<void> {
    const e = this.employee();
    if (!e) return;
    if (!this.confirmAnonymize()) {
      this.confirmAnonymize.set(true);
      return;
    }
    await this.run({}, () => this.api.anonymize(e.id), `${e.name} anonymisiert`);
  }

  protected async toggleActive(): Promise<void> {
    const e = this.employee();
    if (!e) return;
    if (e.active && !this.confirmDeactivate()) {
      this.confirmDeactivate.set(true);
      return;
    }
    await this.run(
      {},
      () => (e.active ? this.api.deactivate(e.id) : this.api.activate(e.id)),
      e.active
        ? `${e.name} deaktiviert (aktiv bis ${formatDate(this.today)})`
        : `${e.name} wieder aktiv`,
    );
  }

  protected openContract(open: boolean): void {
    this.form.controls.withContract.setValue(open);
    this.errors.set({});
  }

  protected close(): void {
    this.dialog().nativeElement.close(); // fires (close) -> closed.emit()
  }

  protected errorOf(field: keyof EmployeeFormValue): string {
    return this.errors()[field] ?? '';
  }

  private current(): EmployeeFormValue {
    return this.form.getRawValue() as EmployeeFormValue;
  }

  /** Shows the given errors, or calls the backend; on success emits `saved` and closes. */
  private async run(
    errors: FormErrors,
    action: () => Promise<unknown>,
    message: string,
    contractOnly = false,
  ) {
    this.errors.set(errors);
    this.serverError.set('');
    if (Object.keys(errors).length > 0) return;
    this.busy.set(true);
    try {
      await action();
      this.saved.emit(message);
      this.close();
    } catch (error) {
      const { fields, other } = mapServerErrors(fieldErrors(error), contractOnly);
      this.errors.set(fields);
      const hasFieldErrors = Object.keys(fields).length > 0;
      this.serverError.set(
        other.length > 0
          ? other.join(' ')
          : hasFieldErrors
            ? 'Bitte die markierten Felder prüfen.'
            : errorMessage(error),
      );
      this.confirmDeactivate.set(false);
      this.confirmAnonymize.set(false);
    } finally {
      this.busy.set(false);
    }
  }
}
