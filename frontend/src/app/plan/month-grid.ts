import { Component, input, output, signal } from '@angular/core';
import { CellProblem, GridDay, GridPick, GridRow } from './month-grid-model';

/**
 * Read-only month grid: one row per person, one column per day, optional extra columns at the end
 * (e.g. Soll / Ist). Names stay on the left while the days scroll. Selectable cells are buttons
 * (keyboard too) and emit `pick`; the picked cell is highlighted. Locked cells get a corner mark;
 * cells and days with a broken rule are red (hard) or amber (soft), the message shows on hover (title)
 * and, for mouse and keyboard, in the note line under the grid.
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

  /** The message of the cell or day under the mouse / with the focus; '' = none. */
  protected readonly note = signal('');

  protected showNote(where: string, problem: CellProblem | undefined): void {
    if (problem) this.note.set(`${where}: ${problem.text}`);
  }

  protected hideNote(): void {
    this.note.set('');
  }

  protected strengthWord(p: CellProblem): string {
    return p.strength === 'HARD' ? 'Harter Verstoß' : 'Weicher Verstoß';
  }

  protected isSelected(rowId: string, date: string): boolean {
    const s = this.selected();
    return !!s && s.rowId === rowId && s.date === date;
  }
}
