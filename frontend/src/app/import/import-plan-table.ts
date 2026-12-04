import { Component, computed, input } from '@angular/core';
import { MonthGrid } from '../plan/month-grid';
import { GridCell, GridRow } from '../plan/month-grid-model';
import { ImportPreview, MATCH_LABELS, contractLabel, dayHeaders, hours } from './import-preview';

/**
 * The plan of an uploaded file in the month grid: one row per person, one column per day, then the
 * hours. Shows the cells exactly as written; cells an open question is about are marked (text as tooltip).
 */
@Component({
  selector: 'app-import-plan-table',
  imports: [MonthGrid],
  template: `
    <app-month-grid
      [days]="days()"
      [rows]="rows()"
      [extraColumns]="extra"
      label="Plan aus der Datei, waagerecht scrollbar"
    />
  `,
})
export class ImportPlanTable {
  readonly preview = input.required<ImportPreview>();

  protected readonly extra = ['Soll', 'Saldo VM', 'Ist', 'Saldo'];
  protected readonly days = computed(() =>
    dayHeaders(this.preview().people, this.preview().holidays),
  );
  /** Cell ("C6") -> text of the question about it (unknown code, unknown mark, inactive station). */
  private readonly flagged = computed(() => {
    const map = new Map<string, string>();
    for (const q of this.preview().questions) {
      for (const cell of q.cells ?? []) map.set(cell, q.text);
    }
    return map;
  });
  protected readonly rows = computed(() =>
    this.preview().people.map((p): GridRow => {
      const contract = p.contract ? contractLabel(p.contract) : (p.contractText ?? '');
      return {
        id: String(p.row),
        name: p.name,
        badge: { label: MATCH_LABELS[p.match], setup: p.match !== 'KNOWN' },
        sub: [p.title, contract].filter(Boolean).join(' · '),
        cells: new Map(
          p.days.map((d): [string, GridCell] => [
            d.date,
            {
              code: d.code,
              marks: d.marks,
              flag: this.flagged().get(d.cell),
              colour: d.colour ?? null,
            },
          ]),
        ),
        extra: [hours(p.soll), hours(p.saldoVm), hours(p.ist), hours(p.saldo)],
      };
    }),
  );
}
