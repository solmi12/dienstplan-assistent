import { Component, ElementRef, OnInit, afterNextRender, inject, input, output, signal, viewChild } from '@angular/core';
import { FormBuilder, ReactiveFormsModule } from '@angular/forms';
import { Building } from '../employees/employee';
import { fieldErrors } from '../employees/employee-api';
import { Icon } from '../shared/icon';
import { errorMessage } from '../shiftcodes/shift-code-api';
import { StationApi, StationErrors, StationRequest, validateStation } from './station-api';

/**
 * Side panel to add a station or change code and name; also deactivate / activate (PDL only).
 * `station` = null adds a new one. Emits `saved` with a short message, `closed` when the panel closes.
 */
@Component({
  selector: 'app-station-form',
  imports: [ReactiveFormsModule, Icon],
  templateUrl: './station-form.html',
  styleUrl: '../shared/drawer-form.scss',
})
export class StationForm implements OnInit {
  readonly station = input<Building | null>(null);
  readonly saved = output<string>();
  readonly closed = output<void>();

  private readonly api = inject(StationApi);
  private readonly dialog = viewChild.required<ElementRef<HTMLDialogElement>>('dialog');

  protected readonly form = inject(FormBuilder).nonNullable.group<StationRequest>({ code: '', name: '' });
  protected readonly errors = signal<StationErrors>({});
  protected readonly serverError = signal('');
  protected readonly busy = signal(false);
  protected readonly confirmDeactivate = signal(false);

  constructor() {
    afterNextRender(() => this.dialog().nativeElement.showModal());
  }

  ngOnInit(): void {
    const s = this.station();
    this.form.setValue({ code: s?.code ?? '', name: s?.name ?? '' });
  }

  protected async save(): Promise<void> {
    const v = this.form.getRawValue();
    const request = { code: v.code.trim(), name: v.name.trim() };
    const original = this.station();
    await this.run(
      validateStation(v),
      () => (original ? this.api.update(original.id, request) : this.api.create(request)),
      `Station ${request.code} gespeichert`,
    );
  }

  /** Deactivating asks once more; activating does not. */
  protected async toggleActive(): Promise<void> {
    const s = this.station();
    if (!s) return;
    if (s.active && !this.confirmDeactivate()) {
      this.confirmDeactivate.set(true);
      return;
    }
    await this.run(
      {},
      () => (s.active ? this.api.deactivate(s.id) : this.api.activate(s.id)),
      s.active ? `Station ${s.code} deaktiviert` : `Station ${s.code} wieder aktiv`,
    );
  }

  protected close(): void {
    this.dialog().nativeElement.close(); // fires (close) -> closed.emit()
  }

  protected errorOf(field: keyof StationRequest): string {
    return this.errors()[field] ?? '';
  }

  private async run(errors: StationErrors, action: () => Promise<unknown>, message: string): Promise<void> {
    this.errors.set(errors);
    this.serverError.set('');
    if (Object.keys(errors).length > 0) return;
    this.busy.set(true);
    try {
      await action();
      this.saved.emit(message);
      this.close();
    } catch (error) {
      const fields: StationErrors = {};
      for (const { field, message: m } of fieldErrors(error)) {
        if (field === 'code' || field === 'name') fields[field] ??= m;
      }
      this.errors.set(fields);
      // 409 (duplicate code, last active station, still someone's home station): the backend's German text
      this.serverError.set(Object.keys(fields).length > 0 ? 'Bitte die markierten Felder prüfen.' : errorMessage(error));
      this.confirmDeactivate.set(false);
    } finally {
      this.busy.set(false);
    }
  }
}
