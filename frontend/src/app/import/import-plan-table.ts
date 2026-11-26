import { Component, computed, input } from '@angular/core';
import {
  ImportPreview,
  MATCH_LABELS,
  contractLabel,
  dayHeaders,
  daysByDate,
  hours,
} from './import-preview';

/**
 * The plan of an uploaded file as a table: one row per person, one column per day, then the hours.
 * Shows the cells exactly as written; cells an open question is about are marked (text as tooltip).
 */
@Component({
  selector: 'app-import-plan-table',
  templateUrl: './import-plan-table.html',
  styleUrl: './import-plan-table.scss',
})
export class ImportPlanTable {
  readonly preview = input.required<ImportPreview>();

  protected readonly matchLabels = MATCH_LABELS;
  protected readonly hours = hours;
  protected readonly contractLabel = contractLabel;

  protected readonly days = computed(() =>
    dayHeaders(this.preview().people, this.preview().holidays),
  );
  protected readonly rows = computed(() =>
    this.preview().people.map((person) => ({ person, byDate: daysByDate(person) })),
  );
  /** Cell ("C6") -> text of the question about it (unknown code, unknown mark, inactive station). */
  protected readonly flagged = computed(() => {
    const map = new Map<string, string>();
    for (const q of this.preview().questions) {
      for (const cell of q.cells ?? []) map.set(cell, q.text);
    }
    return map;
  });
}
