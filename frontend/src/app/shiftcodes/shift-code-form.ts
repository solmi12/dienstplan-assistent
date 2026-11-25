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
import { FormBuilder, ReactiveFormsModule } from '@angular/forms';
import { map } from 'rxjs';
import { Icon } from '../shared/icon';
import { CATEGORIES, ShiftCode, defaultBlocksDay, todayIso } from './shift-code';
import { ShiftCodeApi, errorMessage } from './shift-code-api';
import { FormErrors, ShiftCodeFormValue, formValueFrom, toRequest, validateForm, versionHint } from './shift-code-form-model';

/**
 * Side panel to create or change a shift code (PDL only). `code` = null creates a new one.
 * Emits `saved` with a short message after every successful change, `closed` when the panel closes.
 */
@Component({
  selector: 'app-shift-code-form',
  imports: [ReactiveFormsModule, Icon],
  templateUrl: './shift-code-form.html',
  styleUrl: '../shared/drawer-form.scss',
})
export class ShiftCodeForm implements OnInit {
  readonly code = input<ShiftCode | null>(null);
  readonly saved = output<string>();
  readonly closed = output<void>();

  private readonly api = inject(ShiftCodeApi);
  private readonly dialog = viewChild.required<ElementRef<HTMLDialogElement>>('dialog');

  protected readonly categories = CATEGORIES;
  protected readonly form = inject(FormBuilder).nonNullable.group(formValueFrom(null, todayIso()));
  protected readonly errors = signal<FormErrors>({});
  protected readonly serverError = signal('');
  protected readonly busy = signal(false);
  protected readonly confirmDelete = signal(false);

  private readonly value = toSignal(this.form.valueChanges.pipe(map(() => this.current())), {
    initialValue: formValueFrom(null, todayIso()),
  });
  protected readonly hint = computed(() => versionHint(this.value(), this.code()));
  protected readonly split = computed(() => this.value().split);
  protected readonly lockedCategory = computed(() => ['ABWESEND', 'SCHULE'].includes(this.value().category));
  /** Old versions (with an end date) cannot be changed, only the current one. */
  protected readonly oldVersion = computed(() => !!this.code()?.validTo);

  constructor() {
    afterNextRender(() => this.dialog().nativeElement.showModal());
    // New code: "Ganzer Tag" follows the category (Urlaub, Schule = yes) until the PDL ticks it by hand.
    this.form.controls.category.valueChanges.pipe(takeUntilDestroyed()).subscribe((category) => {
      const blocksDay = this.form.controls.blocksDay;
      if (!this.code() && !blocksDay.dirty) blocksDay.setValue(defaultBlocksDay(category));
    });
  }

  ngOnInit(): void {
    this.form.setValue(formValueFrom(this.code(), todayIso()));
  }

  protected async save(): Promise<void> {
    const value = this.current();
    const errors = validateForm(value, this.code());
    this.errors.set(errors);
    if (Object.keys(errors).length > 0 || this.oldVersion()) return;

    const original = this.code();
    await this.run(
      () => (original ? this.api.update(original.id, toRequest(value, original)) : this.api.create(toRequest(value, null))),
      `${value.code.trim()} gespeichert`,
    );
  }

  protected async toggleActive(): Promise<void> {
    const c = this.code();
    if (!c) return;
    await this.run(
      () => (c.active ? this.api.retire(c.id) : this.api.activate(c.id)),
      c.active ? `${c.code} ausgemustert` : `${c.code} wieder aktiv`,
    );
  }

  /** First click arms the button ("Wirklich löschen?"), the second one deletes. */
  protected async remove(): Promise<void> {
    const c = this.code();
    if (!c) return;
    if (!this.confirmDelete()) {
      this.confirmDelete.set(true);
      return;
    }
    await this.run(() => this.api.delete(c.id), `${c.code} gelöscht`);
  }

  protected close(): void {
    this.dialog().nativeElement.close(); // fires (close) -> closed.emit()
  }

  protected errorOf(field: keyof ShiftCodeFormValue): string {
    return this.errors()[field] ?? '';
  }

  private current(): ShiftCodeFormValue {
    return this.form.getRawValue() as ShiftCodeFormValue;
  }

  private async run(action: () => Promise<unknown>, message: string): Promise<void> {
    this.busy.set(true);
    this.serverError.set('');
    try {
      await action();
      this.saved.emit(message);
      this.close();
    } catch (error) {
      this.serverError.set(errorMessage(error));
      this.confirmDelete.set(false);
    } finally {
      this.busy.set(false);
    }
  }
}
