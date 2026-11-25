import { Component, ElementRef, OnInit, afterNextRender, computed, inject, input, output, signal, viewChild } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { FormBuilder, ReactiveFormsModule } from '@angular/forms';
import { map } from 'rxjs';
import { Icon } from '../shared/icon';
import { errorMessage } from '../shiftcodes/shift-code-api';
import { todayIso } from '../shiftcodes/shift-code';
import { Building, Employee, GROUP_LABELS, StaffGroup } from './employee';
import { EmployeeApi, fieldErrors } from './employee-api';
import { EmployeeFormValue, FormErrors, formValueFrom, mapServerErrors, toRequest, validateForm } from './employee-form-model';

/**
 * Side panel to create a person or change name, title, group and building (PDL only).
 * `employee` = null creates a new one. Emits `saved` with a short message, `closed` when the panel closes.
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

  private readonly value = toSignal(this.form.valueChanges.pipe(map(() => this.current())), {
    initialValue: formValueFrom(null, todayIso()),
  });
  protected readonly withContract = computed(() => this.value().withContract);
  protected readonly noGroup = computed(() => !this.value().group);

  constructor() {
    afterNextRender(() => this.dialog().nativeElement.showModal());
  }

  ngOnInit(): void {
    this.form.setValue(formValueFrom(this.employee(), todayIso()));
  }

  protected async save(): Promise<void> {
    const value = this.current();
    const errors = validateForm(value);
    this.errors.set(errors);
    this.serverError.set('');
    if (Object.keys(errors).length > 0) return;

    const original = this.employee();
    this.busy.set(true);
    try {
      const request = toRequest(value, !original);
      await (original ? this.api.update(original.id, request) : this.api.create(request));
      this.saved.emit(`${request.name} gespeichert`);
      this.close();
    } catch (error) {
      const { fields, other } = mapServerErrors(fieldErrors(error));
      this.errors.set(fields);
      const hasFieldErrors = Object.keys(fields).length > 0;
      this.serverError.set(
        other.length > 0 ? other.join(' ') : hasFieldErrors ? 'Bitte die markierten Felder prüfen.' : errorMessage(error),
      );
    } finally {
      this.busy.set(false);
    }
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
}
