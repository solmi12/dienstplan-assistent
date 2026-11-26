import { Component, computed, inject, input, output, signal } from '@angular/core';
import { errorMessage } from '../shiftcodes/shift-code-api';
import {
  CanOnly,
  CanOnlyApi,
  KINDS,
  PreferenceKind,
  SHIFTS,
  Shift,
  preferenceLabel,
} from './can-only';

/**
 * "Kann nur" or "lieber" (kind) of one person: shows it, and lets the PDL confirm a suggestion with one click, change it
 * (Früh / Spät / Nacht / Geteilt) or remove it. A WBL only reads. Emits `changed` with a short German
 * message after each change, so the parent reloads.
 */
@Component({
  selector: 'app-can-only-editor',
  templateUrl: './can-only-editor.html',
  styleUrl: './can-only-editor.scss',
})
export class CanOnlyEditor {
  readonly employeeId = input.required<string>();
  /** Name for the messages ("Muster, Anna: kann nur Früh bestätigt"). */
  readonly name = input('');
  /** null = no restriction */
  readonly entry = input<CanOnly | null>(null);
  readonly canEdit = input(false);
  readonly kind = input<PreferenceKind>('ONLY');
  readonly changed = output<string>();

  private readonly api = inject(CanOnlyApi);
  protected readonly shifts = SHIFTS;
  protected readonly editing = signal(false);
  protected readonly chosen = signal<Shift[]>([]);
  protected readonly busy = signal(false);
  protected readonly error = signal('');
  protected readonly confirmRemove = signal(false);

  protected readonly info = computed(() => KINDS[this.kind()]);
  protected readonly label = computed(() => {
    const e = this.entry();
    return e ? this.text(e.shifts) : this.info().none;
  });

  private text(shifts: Shift[]): string {
    return preferenceLabel(this.kind(), shifts);
  }

  protected startEdit(): void {
    this.chosen.set(this.entry()?.shifts ?? []);
    this.error.set('');
    this.confirmRemove.set(false);
    this.editing.set(true);
  }

  protected toggle(shift: Shift, event: Event): void {
    const on = (event.target as HTMLInputElement).checked;
    this.chosen.update((list) => (on ? [...list, shift] : list.filter((s) => s !== shift)));
  }

  protected confirm(): void {
    const e = this.entry();
    if (e) this.save(e.shifts, `${this.text(e.shifts)} bestätigt`);
  }

  protected saveEdit(): void {
    if (this.chosen().length === 0) {
      this.error.set(`Mindestens eine Schicht wählen (oder ${this.info().title} entfernen).`);
      return;
    }
    this.save(this.chosen(), `${this.text(this.chosen())} gespeichert`);
  }

  protected async remove(): Promise<void> {
    if (!this.confirmRemove()) {
      this.confirmRemove.set(true);
      return;
    }
    await this.run(
      () => this.api.remove(this.employeeId(), this.kind()),
      this.kind() === 'ONLY' ? 'Einschränkung entfernt (kann alles)' : '„Lieber“ entfernt',
    );
  }

  private save(shifts: Shift[], message: string): Promise<void> {
    return this.run(() => this.api.set(this.employeeId(), shifts, this.kind()), message);
  }

  private async run(action: () => Promise<unknown>, message: string): Promise<void> {
    this.busy.set(true);
    this.error.set('');
    try {
      await action();
      this.editing.set(false);
      this.confirmRemove.set(false);
      this.changed.emit(this.name() ? `${this.name()}: ${message}` : message);
    } catch (error) {
      this.error.set(errorMessage(error));
    } finally {
      this.busy.set(false);
    }
  }
}
