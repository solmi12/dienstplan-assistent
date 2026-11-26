import { Component, input, output } from '@angular/core';

/** Progress of a multi-file import: "Datei 2 von 3: November 2026", skip, next, cancel. */
@Component({
  selector: 'app-import-run-bar',
  template: `
    <section class="run rise-in" aria-live="polite">
      <strong>{{ label() }}</strong>
      @if (reading()) {
        <span class="note">„{{ reading() }}“ wird gelesen …</span>
      }
      <span class="buttons">
        @if (!imported()) {
          <button type="button" class="btn" [disabled]="importing()" (click)="skip.emit()">
            Datei überspringen
          </button>
        } @else {
          <button type="button" class="btn primary" (click)="next.emit()">Weiter</button>
        }
        <button type="button" class="btn ghost" [disabled]="importing()" (click)="cancel.emit()">
          Import abbrechen
        </button>
      </span>
    </section>
  `,
  styles: `
    .run {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      gap: var(--s-2) var(--s-4);
      margin-bottom: var(--s-4);
      padding: var(--s-3) var(--s-4);
      border-radius: var(--r-md);
      background: var(--c-primary-soft);
      color: var(--c-primary-strong);
    }
    .note {
      color: var(--c-text-muted);
    }
    .buttons {
      display: flex;
      flex-wrap: wrap;
      gap: var(--s-2);
      margin-left: auto;
    }
  `,
})
export class ImportRunBar {
  readonly label = input('');
  /** name of the file being read, or '' */
  readonly reading = input('');
  /** the current file is imported: offer "Weiter" instead of "überspringen" */
  readonly imported = input(false);
  readonly importing = input(false);
  readonly skip = output<void>();
  readonly next = output<void>();
  readonly cancel = output<void>();
}
