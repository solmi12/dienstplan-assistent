import { HttpClient, httpResource } from '@angular/common/http';
import { Component, computed, inject, signal } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { fieldErrors } from '../employees/employee-api';
import { APP_SETTINGS } from '../settings';
import { Layout } from './import-layout';
import { uploadErrorMessage } from './import-preview';

/** A layout the app saved from an import (GET /api/import-layouts). */
export interface SavedImportLayout {
  id: string;
  name: string;
  layout: Layout;
  /** false = no longer complete: never tried on a file, best deleted */
  valid: boolean;
  createdAt: string;
  lastUsedAt: string;
}

/** "Namen in Spalte B ab Zeile 4 · Tag 1 in D3 · 1 Zeile pro Person". */
export function layoutSummary(l: Layout): string {
  const parts: string[] = [];
  if (l.nameColumn && l.firstPersonRow) {
    parts.push(
      l.firstNameColumn
        ? `Nachnamen in Spalte ${l.nameColumn}, Vornamen in ${l.firstNameColumn} ab Zeile ${l.firstPersonRow}`
        : `Namen in Spalte ${l.nameColumn} ab Zeile ${l.firstPersonRow}`,
    );
  }
  if (l.firstDayColumn && l.dayHeaderRow)
    parts.push(`Tag 1 in ${l.firstDayColumn}${l.dayHeaderRow}`);
  parts.push(
    l.rowsPerPerson
      ? `${l.rowsPerPerson} ${l.rowsPerPerson === 1 ? 'Zeile' : 'Zeilen'} pro Person`
      : 'Zeilen pro Person automatisch',
  );
  if (l.sheet) parts.push(`Blatt „${l.sheet}“`);
  return parts.join(' · ');
}

/** "2026-12-04T10:15:00Z" -> "04.12.2026". */
function day(iso: string): string {
  return new Intl.DateTimeFormat('de-DE', { dateStyle: 'medium' }).format(new Date(iso));
}

/**
 * "Gespeicherte Aufbauten" on the import page: the layouts the app remembers from earlier imports. The PDL
 * renames them or deletes one (then the next file of that kind is asked again). No browser dialogs: deleting
 * asks once more in the row.
 */
@Component({
  selector: 'app-import-layouts',
  template: `
    @if (layouts.hasValue() && list().length) {
      <details class="saved">
        <summary>Gespeicherte Aufbauten ({{ list().length }})</summary>
        <p class="note">
          Die App liest damit Dateien, die sie nicht von selbst versteht – der zuletzt benutzte
          zuerst. Gelöscht: die nächste Datei dieser Art wird wieder abgefragt.
        </p>
        <ul>
          @for (l of list(); track l.id) {
            <li [class.invalid]="!l.valid">
              @if (editing() === l.id) {
                <label class="field name">
                  Name
                  <input
                    maxlength="200"
                    [value]="draft()"
                    (input)="draft.set(value($event))"
                    (keydown.enter)="save(l)"
                    (keydown.escape)="editing.set(null)"
                    [attr.aria-invalid]="!!error()"
                  />
                  @if (error(); as e) {
                    <span class="error">{{ e }}</span>
                  }
                </label>
                <div class="actions">
                  <button type="button" class="btn primary" [disabled]="busy()" (click)="save(l)">
                    Speichern
                  </button>
                  <button type="button" class="btn ghost" (click)="editing.set(null)">
                    Abbrechen
                  </button>
                </div>
              } @else {
                <div class="text">
                  <strong>{{ l.name }}</strong>
                  @if (!l.valid) {
                    <span class="tag">unvollständig – wird nicht benutzt</span>
                  }
                  <span class="sub">{{ summary(l) }}</span>
                  <span class="sub">Zuletzt benutzt {{ day(l.lastUsedAt) }}</span>
                </div>
                <div class="actions">
                  @if (deleting() === l.id) {
                    <span class="ask">Wirklich löschen?</span>
                    <button
                      type="button"
                      class="btn danger"
                      [disabled]="busy()"
                      (click)="remove(l)"
                    >
                      Löschen
                    </button>
                    <button type="button" class="btn ghost" (click)="deleting.set(null)">
                      Behalten
                    </button>
                  } @else {
                    <button type="button" class="btn ghost" (click)="edit(l)">Umbenennen</button>
                    <button type="button" class="btn ghost" (click)="deleting.set(l.id)">
                      Löschen
                    </button>
                  }
                </div>
              }
            </li>
          }
        </ul>
        @if (failed(); as f) {
          <p class="error" role="alert">{{ f }}</p>
        }
      </details>
    }
  `,
  styleUrl: './import-layouts.scss',
})
export class ImportLayouts {
  private readonly http = inject(HttpClient);
  private readonly url = `${inject(APP_SETTINGS).apiUrl}/import-layouts`;

  protected readonly layouts = httpResource<SavedImportLayout[]>(() => this.url);
  protected readonly list = computed(() => (this.layouts.hasValue() ? this.layouts.value() : []));
  protected readonly editing = signal<string | null>(null);
  protected readonly deleting = signal<string | null>(null);
  protected readonly draft = signal('');
  protected readonly error = signal('');
  protected readonly failed = signal('');
  protected readonly busy = signal(false);
  protected readonly summary = (l: SavedImportLayout) => layoutSummary(l.layout);
  protected readonly day = day;

  protected value(event: Event): string {
    return (event.target as HTMLInputElement).value;
  }

  protected edit(l: SavedImportLayout): void {
    this.deleting.set(null);
    this.error.set('');
    this.draft.set(l.name);
    this.editing.set(l.id);
  }

  protected async save(l: SavedImportLayout): Promise<void> {
    if (!this.draft().trim()) {
      this.error.set('Name fehlt');
      return;
    }
    this.busy.set(true);
    try {
      const saved = await firstValueFrom(
        this.http.put<SavedImportLayout>(`${this.url}/${l.id}`, { name: this.draft() }),
      );
      this.layouts.update((all) => all?.map((x) => (x.id === saved.id ? saved : x)));
      this.editing.set(null);
    } catch (e) {
      this.error.set(fieldErrors(e)[0]?.message ?? uploadErrorMessage(e));
    } finally {
      this.busy.set(false);
    }
  }

  protected async remove(l: SavedImportLayout): Promise<void> {
    this.busy.set(true);
    this.failed.set('');
    try {
      await firstValueFrom(this.http.delete<void>(`${this.url}/${l.id}`));
      this.layouts.update((all) => all?.filter((x) => x.id !== l.id));
    } catch (e) {
      this.failed.set(uploadErrorMessage(e));
    } finally {
      this.deleting.set(null);
      this.busy.set(false);
    }
  }
}
