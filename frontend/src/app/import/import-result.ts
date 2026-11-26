import { Component, computed, input, output } from '@angular/core';
import { RouterLink } from '@angular/router';
import { formatDate } from '../employees/employee';
import { ImportResult } from './import-answers';
import { monthLabel } from './import-preview';

/** What the import saved and skipped, and the rule check of the imported month. */
@Component({
  selector: 'app-import-result',
  imports: [RouterLink],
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
                <span class="cell">{{ c.cell }}</span> {{ c.code }} bei {{ c.name }}
              </li>
            }
          </ul>
        }
      </section>
    }

    <section class="block rise-in">
      <h2>Regelprüfung</h2>
      @if (!r.ruleCheck.violations.length) {
        <p class="clean">Keine Regelverstöße im importierten Plan.</p>
      } @else {
        <p class="counts">
          <span class="badge hard">{{ r.ruleCheck.hardCount }} harte</span>
          <span class="badge soft">{{ r.ruleCheck.softCount }} weiche</span>
          Verstöße
        </p>
        <ul class="violations">
          @for (v of r.ruleCheck.violations; track $index) {
            <li class="violation" [class.hard]="v.strength === 'HARD'">
              <span class="date">{{ date(v.date) }}</span>
              <span class="kind">{{ v.strength === 'HARD' ? 'Hart' : 'Weich' }}</span>
              <span class="msg">
                {{ v.message }}
                @if (v.hint) {
                  <span class="hint">{{ v.hint }}</span>
                }
              </span>
            </li>
          }
        </ul>
      }
    </section>
  `,
  styleUrl: './import-result.scss',
})
export class ImportResultView {
  readonly result = input.required<ImportResult>();
  readonly again = output<void>();

  protected readonly month = computed(() => monthLabel(this.result().month));
  protected readonly skippedPeople = computed(() =>
    this.result()
      .skipped.people.map((p) => p.name)
      .join(', '),
  );
  protected readonly date = formatDate;
}
