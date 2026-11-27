import { Component, computed, input, signal } from '@angular/core';
import { groupLabel } from '../employees/employee';
import { hours } from '../import/import-preview';
import { shortDate } from '../plan/month-grid-model';
import { timesOf } from '../schedule/schedule';
import { ReplacementResult, TOP } from './replacement';

/** One day of "Ersatz finden": the shift, the best candidates with reasons (top 3, then "mehr"), and who is out. */
@Component({
  selector: 'app-replacement-result',
  templateUrl: './replacement-result.html',
  styleUrl: './replacement-result.scss',
})
export class ReplacementResultView {
  readonly result = input.required<ReplacementResult>();

  protected readonly showAll = signal(false);
  protected readonly shortDate = shortDate;
  protected readonly groupLabel = groupLabel;
  protected readonly top = TOP;

  protected readonly times = computed(() =>
    timesOf({ ...this.result().shift, start2: null, end2: null }),
  );
  protected readonly shown = computed(() =>
    this.showAll() ? this.result().candidates : this.result().candidates.slice(0, TOP),
  );
  protected readonly more = computed(() => this.result().candidates.length - TOP);

  protected saldo(value: number | null): string {
    return value === null ? '' : hours(value);
  }
}
