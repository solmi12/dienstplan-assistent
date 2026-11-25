import { Component, ElementRef, OnInit, afterNextRender, computed, inject, input, output, signal, viewChild } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { FormBuilder, ReactiveFormsModule } from '@angular/forms';
import { map } from 'rxjs';
import { Icon } from '../shared/icon';
import { errorMessage } from '../shiftcodes/shift-code-api';
import { todayIso } from '../shiftcodes/shift-code';
import { Building, Employee, GROUP_LABELS, StaffGroup, contractDates, contractHours, formatDate } from './employee';
import { EmployeeApi, fieldErrors } from './employee-api';
import {
  EmployeeFormValue,
  FormErrors,
  contractHint,
  formValueFrom,
  mapServerErrors,
  toContractRequest,
  toRequest,
  validateContract,
  validateForm,
  validatePerson,
} from './employee-form-model';

/**
 * Side panel for one person (PDL only). `employee` = null creates a new one (optionally with the first
 * contract). For an existing person: change name, title, group and building; add a new contract from a
 * date; deactivate or activate. Emits `saved` with a short message after every change, `closed` on close.
 */
@Component({
  selector: 'app-employee-form',
  imports: [ReactiveFormsModule, Icon],
  templateUrl: './employee-form.html',
  styleUrl: '../shared/drawer-form.scss',
})
export class EmployeeForm implements OnInit {
  readonly employee = input<Employee | null>(null);
  readonly buildings = input<Building[]>([]);
  readonly saved = output<string>();
  readonly closed = output<void>();

  private readonly api = inject(EmployeeApi);
  private readonly dialog = viewChild.required<ElementRef<HTMLDialogElement>>('dialog');

  protected readonly groups = Object.entries(GROUP_LABELS) as [StaffGroup, string][];
  protected readonly form = inject(FormBuilder).nonNullable.group(formValueFrom(null, todayIso()));
  protected readonly errors = signal<FormErrors>({});
  protected readonly serverError = signal('');
  protected readonly busy = signal(false);
  protected readonly confirmDeactivate = signal(false);

  private readonly value = toSignal(this.form.valueChanges.pipe(map(() => this.current())), {
    initialValue: formValueFrom(null, todayIso()),
  });
  protected readonly withContract = computed(() => this.value().withContract);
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

  constructor() {
    afterNextRender(() => this.dialog().nativeElement.showModal());
  }

  ngOnInit(): void {
    this.form.setValue(formValueFrom(this.employee(), todayIso()));
  }

  /** New person (with the first contract if entered), or name, title, group and building. */
  protected async save(): Promise<void> {
    const value = this.current();
    const original = this.employee();
    if (original && value.withContract) {
      // Enter in a contract field submits the whole form: never drop the new contract silently.
      this.serverError.set('Bitte den neuen Vertrag zuerst speichern oder verwerfen.');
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

  /** Deactivating asks once more ("Wirklich deaktivieren?"); activating does not. */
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
      e.active ? `${e.name} deaktiviert` : `${e.name} wieder aktiv`,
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
  private async run(errors: FormErrors, action: () => Promise<unknown>, message: string, contractOnly = false) {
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
        other.length > 0 ? other.join(' ') : hasFieldErrors ? 'Bitte die markierten Felder prüfen.' : errorMessage(error),
      );
      this.confirmDeactivate.set(false);
    } finally {
      this.busy.set(false);
    }
  }
}
