import { Component, computed, input } from '@angular/core';
import { ShiftCode, daySegments, formatHours, formatTime, qualificationLabel } from './shift-code';

/** One line of the legend: code, name, times, qualifications, a 24-hour bar and the hours. */
@Component({
  selector: 'app-shift-code-row',
  templateUrl: './shift-code-row.html',
  styleUrl: './shift-code-row.scss',
  host: { '[style.--cat]': 'color()' },
})
export class ShiftCodeRow {
  readonly code = input.required<ShiftCode>();
  readonly color = input.required<string>();

  protected readonly start = computed(() => formatTime(this.code().start));
  protected readonly end = computed(() => formatTime(this.code().end));
  protected readonly hours = computed(() => formatHours(this.code().hours));
  protected readonly segments = computed(() => daySegments(this.code().start, this.code().end));
  protected readonly qualifications = computed(() => this.code().allowedQualifications.map(qualificationLabel));
}
