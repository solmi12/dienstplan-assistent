import { Component, input, output } from '@angular/core';
import { GridDay, GridPick, GridRow } from './month-grid-model';

/**
 * Read-only month grid: one row per person, one column per day, optional extra columns at the end
 * (e.g. Soll / Ist). Names stay on the left while the days scroll. Selectable cells are buttons
 * (keyboard too) and emit `pick`; the picked cell is highlighted.
 */
@Component({
  selector: 'app-month-grid',
  templateUrl: './month-grid.html',
  styleUrl: './month-grid.scss',
})
export class MonthGrid {
  readonly days = input.required<GridDay[]>();
  readonly rows = input.required<GridRow[]>();
  readonly extraColumns = input<string[]>([]);
  readonly label = input('Monatsplan, waagerecht scrollbar');
  readonly selected = input<GridPick | null>(null);
  readonly pick = output<GridPick>();

  protected isSelected(rowId: string, date: string): boolean {
    const s = this.selected();
    return !!s && s.rowId === rowId && s.date === date;
  }
}
