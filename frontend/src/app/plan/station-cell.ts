import { Component, ElementRef, input, output, signal, viewChild } from '@angular/core';
import { RouterLink } from '@angular/router';
import { StationChoice, StationPick } from './month-grid-model';

/**
 * The home station of one plan row, next to the name. Read-only text without `options` ("–" = none).
 * With `options` (PDL) a button; it opens the station list right in the cell (in the flow, not floating,
 * so the scrolling plan never clips it). Picking one emits `pick`; Escape or "Abbrechen" closes it, the
 * focus goes back to the button.
 */
@Component({
  selector: 'app-station-cell',
  imports: [RouterLink],
  template: `
    @if (options(); as opts) {
      <button
        #btn
        type="button"
        class="station-btn"
        [class.empty]="!station()"
        [attr.aria-expanded]="open()"
        [attr.aria-label]="'Stammstation von ' + name() + ': ' + (station() ?? 'keine') + ', ändern'"
        (click)="open.set(!open())"
      >
        {{ station() ?? '–' }}
      </button>
      @if (open()) {
        <div class="station-pop" role="group" [attr.aria-label]="'Stammstation für ' + name()">
          @if (opts.length) {
            @for (o of opts; track o.id) {
              <button
                type="button"
                [class.on]="o.code === station()"
                [attr.aria-pressed]="o.code === station()"
                (click)="choose(o.id)"
              >
                {{ o.code }} <span class="muted">{{ o.name }}</span>
              </button>
            }
            @if (station()) {
              <button type="button" (click)="choose(null)">Keine Stammstation</button>
            }
          } @else {
            <p class="st-none">
              Noch keine Station angelegt.
              <a routerLink="/regeln/stationen">Stationen anlegen</a>
            </p>
          }
          <button type="button" class="muted" (click)="close()">Abbrechen</button>
        </div>
      }
    } @else {
      <span class="station-text" [attr.aria-label]="'Stammstation: ' + (station() ?? 'keine')">{{
        station() ?? '–'
      }}</span>
    }
  `,
  styleUrl: './station-cell.scss',
  // Escape closes the list wherever the focus is in the cell (also on the station button)
  host: { '(keydown.escape)': 'open() && close()' },
})
export class StationCell {
  readonly rowId = input.required<string>();
  readonly name = input.required<string>();
  /** station code, null = none */
  readonly station = input<string | null>(null);
  /** stations to pick from; null = read-only */
  readonly options = input<StationChoice[] | null>(null);
  readonly pick = output<StationPick>();

  protected readonly open = signal(false);
  private readonly btn = viewChild<ElementRef<HTMLButtonElement>>('btn');

  protected choose(buildingId: string | null): void {
    this.pick.emit({ rowId: this.rowId(), buildingId });
    this.close();
  }

  protected close(): void {
    this.open.set(false);
    this.btn()?.nativeElement.focus();
  }
}
