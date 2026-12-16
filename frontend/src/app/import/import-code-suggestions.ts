import { Component, input, output, signal } from '@angular/core';
import { CATEGORIES, ShiftCategory } from '../shiftcodes/shift-code';
import { CodeDecision, CodeSuggestion } from './import-preview';

/** "06:00:00" -> "06:00" */
function hhmm(time: string | null): string {
  return time ? time.slice(0, 5) : '';
}

/** What the PDL changed on one suggestion before approving it. */
interface Edit {
  category?: ShiftCategory;
  hours?: string;
}

/** Paid hours as written: "7,50" or "7.50" -> "7.50"; anything else = null. */
export function normalHours(text: string): string | null {
  const t = text.trim().replace(',', '.');
  return /^\d{1,2}(\.\d{1,2})?$/.test(t) ? t : null;
}

/**
 * The unknown codes the AI found in the document's legend. The PDL approves (saved as a new shift code of the
 * home) or rejects each one; nothing is saved before. The page sends the decision and shows the new preview.
 */
@Component({
  selector: 'app-import-code-suggestions',
  template: `
    <section class="block rise-in" aria-label="Neue Dienstcodes aus der Legende">
      <h2>Neue Dienstcodes aus der Legende</h2>
      <p class="note">
        Diese Codes kennt die App noch nicht. Die KI hat sie in der Legende des Dokuments gefunden. Bitte mit der
        Legendenzeile vergleichen und übernehmen oder ablehnen. Erst beim Übernehmen wird der Code gespeichert.
      </p>
      <ul class="suggestions">
        @for (s of suggestions(); track s.code) {
          <li class="suggestion" [attr.data-code]="s.code">
            <div class="head">
              <span class="code">{{ s.code }}</span>
              <span class="name">{{ s.name }}</span>
            </div>
            <p class="legend">
              <span class="label">Legende:</span> „{{ s.legendText }}“
            </p>
            <dl class="facts">
              <div>
                <dt>Zeit</dt>
                <dd>
                  @if (s.start) {
                    {{ hhmm(s.start) }}–{{ hhmm(s.end) }}
                    @if (s.night) {
                      <span class="tag">über Nacht</span>
                    }
                  } @else {
                    keine
                  }
                </dd>
              </div>
              <div>
                <dt>Ganzer Tag</dt>
                <dd>{{ s.blocksDay ? 'ja' : 'nein' }}</dd>
              </div>
            </dl>
            <div class="inputs">
              <label>
                Art
                <!-- [selected] per option: a [value] on the select is set before the options exist -->
                <select
                  (change)="setCategory(s, $any($event.target).value)"
                  [attr.aria-invalid]="!!problem(s, 'category')"
                >
                  @if (!category(s)) {
                    <option value="" selected>bitte wählen</option>
                  }
                  @for (c of categories; track c.key) {
                    <option [value]="c.key" [selected]="c.key === category(s)">{{ c.label }}</option>
                  }
                </select>
              </label>
              <label>
                Bezahlte Stunden
                <input
                  type="text"
                  inputmode="decimal"
                  placeholder="z. B. 7,50"
                  [value]="hoursText(s)"
                  (input)="setHours(s, $any($event.target).value)"
                  [attr.aria-invalid]="!!problem(s, 'hours')"
                />
              </label>
            </div>
            @for (m of messages(s); track m) {
              <p class="error" role="alert">{{ m }}</p>
            }
            <div class="actions">
              <button type="button" class="btn primary" [disabled]="busy()" (click)="approve(s)">
                Übernehmen
              </button>
              <button type="button" class="btn ghost" [disabled]="busy()" (click)="reject(s)">
                Ablehnen
              </button>
            </div>
          </li>
        }
      </ul>
    </section>
  `,
  styleUrl: './import-code-suggestions.scss',
})
export class ImportCodeSuggestions {
  readonly suggestions = input.required<CodeSuggestion[]>();
  readonly busy = input(false);
  /** Server messages per code, e.g. { "N2": "Bitte eine Art wählen." } */
  readonly serverErrors = input<Record<string, string>>({});
  readonly decide = output<CodeDecision>();

  protected readonly categories = CATEGORIES;
  protected readonly hhmm = hhmm;
  private readonly edits = signal<Record<string, Edit>>({});
  private readonly tried = signal<Record<string, boolean>>({});

  protected category(s: CodeSuggestion): ShiftCategory | null {
    return this.edits()[s.code]?.category ?? s.category;
  }

  protected hoursText(s: CodeSuggestion): string {
    return this.edits()[s.code]?.hours ?? (s.hours ?? '').replace('.', ',');
  }

  protected setCategory(s: CodeSuggestion, value: string): void {
    this.edit(s, { category: value as ShiftCategory });
  }

  protected setHours(s: CodeSuggestion, value: string): void {
    this.edit(s, { hours: value });
  }

  /** Own check before sending; null = fine. */
  protected problem(s: CodeSuggestion, field: 'category' | 'hours'): string | null {
    if (!this.tried()[s.code]) return null;
    if (field === 'category') return this.category(s) ? null : 'Bitte eine Art wählen.';
    const text = this.hoursText(s);
    if (text.trim() === '') return null; // no hours: allowed (e.g. Urlaub without hours in the legend)
    return normalHours(text) ? null : 'Stunden bitte wie in der Legende, z. B. 7,50.';
  }

  protected messages(s: CodeSuggestion): string[] {
    const own = [this.problem(s, 'category'), this.problem(s, 'hours')].filter((m): m is string => !!m);
    const server = this.serverErrors()[s.code];
    return server ? [...own, server] : own;
  }

  protected approve(s: CodeSuggestion): void {
    this.tried.update((t) => ({ ...t, [s.code]: true }));
    if (this.problem(s, 'category') || this.problem(s, 'hours')) return;
    const decision: CodeDecision = { code: s.code, approve: true };
    const category = this.category(s);
    if (category && category !== s.category) decision.category = category;
    const hours = normalHours(this.hoursText(s));
    if (hours && hours !== s.hours) decision.hours = hours;
    this.decide.emit(decision);
  }

  protected reject(s: CodeSuggestion): void {
    this.decide.emit({ code: s.code, approve: false });
  }

  private edit(s: CodeSuggestion, change: Edit): void {
    this.edits.update((e) => ({ ...e, [s.code]: { ...e[s.code], ...change } }));
  }
}
