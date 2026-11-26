import { Component, computed, inject, input, output, signal } from '@angular/core';
import { errorMessage } from '../shiftcodes/shift-code-api';
import { CanOnly, CanOnlyApi, KINDS, PreferenceKind } from './can-only';
import { CanOnlyEditor } from './can-only-editor';

/**
 * "Kann nur" / "Lieber" – bitte bestätigen (kind): the suggestions an import learned, one line per person, each with
 * Bestätigen / Ändern / Entfernen. "Alle bestätigen" confirms all as suggested (one call per person;
 * stops at the first error and says who is left).
 */
@Component({
  selector: 'app-can-only-review',
  imports: [CanOnlyEditor],
  template: `
    @if (open().length) {
      <section class="review rise-in" [attr.aria-labelledby]="titleId()">
        <header>
          <div>
            <h2 [id]="titleId()">{{ info().title }} – bitte bestätigen</h2>
            <p class="intro">
              @if (kind() === 'ONLY') {
                Aus den Plänen gelernt: diese Personen arbeiten (fast) nur diese Dienste. Bis Sie
                bestätigen, fragt die Regelprüfung nach („Bitte bestätigen“).
              } @else {
                Aus den Plänen gelernt: diese Personen arbeiten meist diese Dienste. „Lieber“ zeigt
                die App und nutzt die Planung; die Regelprüfung prüft es nicht.
              }
            </p>
          </div>
          @if (canEdit() && open().length > 1) {
            <button
              type="button"
              class="btn"
              [class.armed]="armed()"
              [disabled]="busy()"
              (click)="confirmAll()"
            >
              {{
                busy()
                  ? 'Bestätigt …'
                  : armed()
                    ? 'Wirklich alle ' + open().length + ' bestätigen?'
                    : 'Alle ' + open().length + ' bestätigen'
              }}
            </button>
          }
        </header>
        @if (error(); as e) {
          <p class="error" role="alert">{{ e }}</p>
        }
        <ul>
          @for (c of open(); track c.employeeId) {
            <li>
              <span class="name">{{ c.name }}</span>
              <app-can-only-editor
                [employeeId]="c.employeeId"
                [name]="c.name"
                [entry]="c"
                [canEdit]="canEdit()"
                [kind]="kind()"
                (changed)="changed.emit($event)"
              />
            </li>
          }
        </ul>
      </section>
    }
  `,
  styleUrl: './can-only-review.scss',
})
export class CanOnlyReview {
  /** All entries of the home; only the unconfirmed ones are shown. */
  readonly entries = input<CanOnly[]>([]);
  readonly canEdit = input(false);
  readonly kind = input<PreferenceKind>('ONLY');
  readonly changed = output<string>();

  private readonly api = inject(CanOnlyApi);
  protected readonly info = computed(() => KINDS[this.kind()]);
  protected readonly titleId = computed(() => `pref-title-${this.kind()}`);
  protected readonly open = computed(() => this.entries().filter((c) => !c.confirmed));
  protected readonly busy = signal(false);
  protected readonly armed = signal(false);
  protected readonly error = signal('');

  protected async confirmAll(): Promise<void> {
    if (!this.armed()) {
      this.armed.set(true);
      return;
    }
    const list = this.open();
    this.busy.set(true);
    this.error.set('');
    let done = 0;
    try {
      for (const c of list) {
        await this.api.set(c.employeeId, c.shifts, this.kind());
        done++;
      }
    } catch (error) {
      this.error.set(`Bei ${list[done].name} hat es nicht geklappt: ${errorMessage(error)}`);
    } finally {
      this.busy.set(false);
      this.armed.set(false);
      if (done > 0)
        this.changed.emit(`${done} ${done === 1 ? 'Vorschlag' : 'Vorschläge'} bestätigt`);
    }
  }
}
