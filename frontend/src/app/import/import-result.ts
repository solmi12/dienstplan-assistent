import { Component, computed, input, output } from '@angular/core';
import { RouterLink } from '@angular/router';
import { preferenceLabel } from '../canonly/can-only';
import { Names } from '../rulecheck/violations';
import { ViolationList } from '../rulecheck/violation-list';
import { ImportResult } from './import-answers';
import { monthLabel } from './import-preview';

/** What the import saved and skipped, and the rule check of the imported month. */
@Component({
  selector: 'app-import-result',
  imports: [RouterLink, ViolationList],
  template: `
    @let r = result();
    <section class="done rise-in" role="status">
      <h2>{{ month() }} ist importiert.</h2>
      <ul class="facts">
        <li>
          <strong>{{ r.created.employees.length }}</strong> neue Personen
        </li>
        <li>
          <strong>{{ r.created.stations.length }}</strong> neue Stationen
        </li>
        <li>
          <strong>{{ r.created.codes.length }}</strong> neue Schichtcodes
        </li>
      </ul>
      @if (r.created.employees.length) {
        <p class="note">
          Neue Personen brauchen evtl. noch Gruppe und Vertrag:
          <a routerLink="/mitarbeitende">Zu den Mitarbeitenden</a>
        </p>
      }
      @if (r.created.codes.length) {
        <p class="note">
          Bei neuen Codes fehlt noch, wer sie arbeiten darf:
          <a routerLink="/schichtcodes">Zu den Schichtcodes</a>
        </p>
      }
      @if (r.layout; as l) {
        <p class="note">
          @if (l.created) {
            Aufbau gespeichert als <strong>„{{ l.name }}“</strong>: die nächste Datei dieser Art
            liest die App damit von selbst.
          } @else {
            Gelesen mit dem gespeicherten Aufbau <strong>„{{ l.name }}“</strong>.
          }
        </p>
      }
      <button type="button" class="btn" (click)="again.emit()">Weitere Datei importieren</button>
    </section>

    @if (r.skipped.people.length || r.skipped.cells.length) {
      <section class="block rise-in">
        <h2>Nicht übernommen</h2>
        @if (r.skipped.people.length) {
          <p>Personen: {{ skippedPeople() }}</p>
        }
        @if (r.skipped.cells.length) {
          <ul class="cells">
            @for (c of r.skipped.cells; track c.cell) {
              <li>
                <span class="cell">{{ c.cell }}</span>
                @if (c.code.startsWith('#')) {
                  <span class="swatch" [style.background-color]="c.code"></span> Farbe
                } @else {
                  {{ c.code }}
                }
                bei {{ c.name }}
              </li>
            }
          </ul>
        }
      </section>
    }

    @if (kept().length) {
      <section class="block rise-in">
        <h2>Einträge der App behalten</h2>
        <p>
          Hier gilt weiter, was in der App eingetragen war; der Code aus der Datei wurde nicht
          übernommen.
        </p>
        <ul class="cells kept">
          @for (k of kept(); track k.cell + k.date) {
            <li>
              <span class="cell">{{ k.cell }}</span> {{ k.name }}, {{ day(k.date) }}:
              <strong>{{ k.appCode }}</strong> statt {{ k.fileCode }}
            </li>
          }
        </ul>
      </section>
    }

    @if (suggestions().length) {
      <section class="block rise-in">
        <h2>„Kann nur“ und „lieber“ – Vorschläge</h2>
        <p>
          Aus den gespeicherten Plänen gelernt. Bitte bestätigen oder ändern. Bis dahin fragt die
          Regelprüfung bei „kann nur“ nach; „lieber“ prüft sie nie.
        </p>
        <ul class="suggestions">
          @for (s of suggestions(); track s.employeeId + s.type) {
            <li>
              <strong>{{ s.name }}</strong>: {{ label(s.type, s.shifts) }}?
              <span class="sub">({{ s.percent }} % von {{ s.shiftCount }} Diensten)</span>
            </li>
          }
        </ul>
        <a class="btn primary" routerLink="/mitarbeitende">Vorschläge bestätigen</a>
      </section>
    }

    <section class="block rise-in">
      <h2>Regelprüfung</h2>
      <app-violation-list [result]="r.ruleCheck" [names]="names()" />
    </section>
  `,
  styleUrl: './import-result.scss',
})
export class ImportResultView {
  readonly result = input.required<ImportResult>();
  /** Names for the ids in the rule check (people of the file and the app, stations). */
  readonly names = input<Names>({ people: new Map(), stations: new Map() });
  readonly again = output<void>();

  protected readonly suggestions = computed(() => this.result().preferenceSuggestions ?? []);
  protected readonly kept = computed(() => this.result().keptAppEntries ?? []);
  /** "2027-02-03" -> "03.02." */
  protected day(date: string): string {
    return `${date.slice(8, 10)}.${date.slice(5, 7)}.`;
  }
  protected readonly label = preferenceLabel;
  protected readonly month = computed(() => monthLabel(this.result().month));
  protected readonly skippedPeople = computed(() =>
    this.result()
      .skipped.people.map((p) => p.name)
      .join(', '),
  );
}
