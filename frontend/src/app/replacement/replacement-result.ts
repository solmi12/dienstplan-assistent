import { NgTemplateOutlet } from '@angular/common';
import { Component, computed, input, signal } from '@angular/core';
import { groupLabel } from '../employees/employee';
import { hours } from '../import/import-preview';
import { shortDate } from '../plan/month-grid-model';
import { timesOf } from '../schedule/schedule';
import { ReplacementResult, TOP, orderCandidates } from './replacement';

/**
 * One day of "Ersatz finden": the shift, the best candidates with reasons (top 3, then "mehr"),
 * then the emergency candidates (confirmed "kann nur" broken; always shown, as a warning, the PDL
 * decides), then who is not possible (collapsed, with reasons).
 */
@Component({
  selector: 'app-replacement-result',
  imports: [NgTemplateOutlet],
  templateUrl: './replacement-result.html',
  styleUrl: './replacement-result.scss',
})
export class ReplacementResultView {
  readonly result = input.required<ReplacementResult>();

  protected readonly showAll = signal(false);
  protected readonly shortDate = shortDate;
  protected readonly groupLabel = groupLabel;
  protected readonly top = TOP;

  /** "06:15–13:45", split shifts "06:00–10:00 und 17:00–20:00"; '' without a shift */
  protected readonly times = computed(() => {
    const shift = this.result().shift;
    return shift ? timesOf(shift) : '';
  });
  private readonly ordered = computed(() => orderCandidates(this.result().candidates));
  protected readonly lastResort = computed(() => this.ordered().lastResort);
  protected readonly shown = computed(() =>
    this.showAll() ? this.ordered().normal : this.ordered().normal.slice(0, TOP),
  );
  protected readonly more = computed(() => this.ordered().normal.length - TOP);

  protected readonly hours = hours;

  /** "Saldo danach: -4,50 Std."; "Saldo unbekannt" when the backend has no balance */
  protected saldo(value: number | null): string {
    return value === null ? 'Saldo unbekannt' : `Saldo danach: ${hours(value)} Std.`;
  }
}
