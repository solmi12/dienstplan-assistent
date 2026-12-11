import { Component, ElementRef, inject, input, output, signal } from '@angular/core';
import {
  CellProblem,
  GridDay,
  GridPick,
  GridRow,
  GridSelection,
  StationChoice,
  StationPick,
  isOutside,
  outsideText,
  rangeTo,
  toggleDay,
} from './month-grid-model';
import { StationCell } from './station-cell';
import { CounterRow } from './staffing-count';

/**
 * Read-only month grid: one row per person, one column per day, optional extra columns at the end
 * (e.g. Soll / Ist). Names stay on the left while the days scroll. Selectable cells are buttons
 * (keyboard too) and emit `pick`; the picked cell is highlighted. Locked cells get a corner mark;
 * cells and days with a broken rule are red (hard) or amber (soft), the message shows on hover (title)
 * and, for mouse and keyboard, in the note line under the grid.
 *
 * Selection mode (`selectMode`, off by default): every day cell is a button; the PDL selects several
 * days of ONE person. Click / Enter / Space toggles a day, Shift adds the range from the last clicked
 * day, arrows move along the row (Shift+arrow extends), Escape clears. The parent holds the selection
 * (`selection` in, `selectionChange` out).
 * Days outside a row's active range (`GridRow.active`, "Aktiv ab / bis") are greyed out and never selectable;
 * a Shift range skips them.
 *
 * Station column (`stationColumn`): the row's home station next to the name, always there (empty "–" when
 * none), see StationCell. With `stationOptions` (PDL) the PDL picks a station there: `stationChange`.
 */
@Component({
  selector: 'app-month-grid',
  imports: [StationCell],
  templateUrl: './month-grid.html',
  styleUrls: ['./month-grid.scss', './month-grid-counter.scss'],
})
export class MonthGrid {
  readonly days = input.required<GridDay[]>();
  readonly rows = input.required<GridRow[]>();
  readonly extraColumns = input<string[]>([]);
  readonly label = input('Monatsplan, waagerecht scrollbar');
  readonly selected = input<GridPick | null>(null);
  readonly pick = output<GridPick>();
  readonly selectMode = input(false);
  readonly selection = input<GridSelection | null>(null);
  readonly selectionChange = output<GridSelection | null>();
  readonly stationColumn = input(false);
  /** Stations the PDL can pick; null = the station column is read-only. */
  readonly stationOptions = input<StationChoice[] | null>(null);
  readonly stationChange = output<StationPick>();
  /** Counter rows under the people ("Früh AB 1+2" per day); none = no footer. */
  readonly counters = input<CounterRow[]>([]);



  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);

  /** The message of the cell or day under the mouse / with the focus; '' = none. */
  protected readonly note = signal('');

  protected showNote(where: string, problem: CellProblem | undefined): void {
    if (problem) this.note.set(`${where}: ${problem.text}`);
  }

  protected hideNote(): void {
    this.note.set('');
  }

  protected strengthWord(p: CellProblem): string {
    return p.strength === 'HARD'
      ? 'Harter Verstoß'
      : p.strength === 'ASK'
        ? 'Zu bestätigen'
        : 'Weicher Verstoß';
  }

  protected readonly isOutside = isOutside;
  protected readonly outsideText = outsideText;

  /** The days of a row that can be selected (inside its active range). */
  private selectableDays(rowId: string): GridDay[] {
    const range = this.rows().find((r) => r.id === rowId)?.active;
    return this.days().filter((d) => !isOutside(range, d.date));
  }

  protected inSelection(rowId: string, date: string): boolean {
    const s = this.selection();
    return !!s && s.rowId === rowId && s.dates.includes(date);
  }

  protected onSelectClick(rowId: string, date: string, event: MouseEvent): void {
    this.selectionChange.emit(
      event.shiftKey
        ? rangeTo(this.selection(), rowId, date, this.selectableDays(rowId))
        : toggleDay(this.selection(), rowId, date),
    );
  }

  /** Keys on a cell in selection mode. Enter/Space without Shift come as a normal click. */
  protected onSelectKey(rowId: string, date: string, event: KeyboardEvent): void {
    if (event.key === 'Escape') {
      if (this.selection()) {
        event.preventDefault();
        this.selectionChange.emit(null);
      }
      return;
    }
    if ((event.key === ' ' || event.key === 'Enter') && event.shiftKey) {
      event.preventDefault(); // else the browser would also fire a click
      this.selectionChange.emit(rangeTo(this.selection(), rowId, date, this.selectableDays(rowId)));
      return;
    }
    if (event.key !== 'ArrowLeft' && event.key !== 'ArrowRight') return;
    const order = this.selectableDays(rowId).map((d) => d.date);
    const next = order[order.indexOf(date) + (event.key === 'ArrowRight' ? 1 : -1)];
    if (!next) return;
    event.preventDefault();
    this.cellButton(rowId, next)?.focus();
    if (event.shiftKey) {
      this.selectionChange.emit(rangeTo(this.selection(), rowId, next, this.selectableDays(rowId)));
    }
  }

  private cellButton(rowId: string, date: string): HTMLButtonElement | null {
    return this.host.nativeElement.querySelector<HTMLButtonElement>(
      `button[data-row="${CSS.escape(rowId)}"][data-date="${date}"]`,
    );
  }

  protected isSelected(rowId: string, date: string): boolean {
    const s = this.selected();
    return !!s && s.rowId === rowId && s.date === date;
  }
}
