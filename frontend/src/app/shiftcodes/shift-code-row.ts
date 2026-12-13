import { Component, computed, input, output } from '@angular/core';
import { Icon } from '../shared/icon';
import { ShiftCode, codeSegments, formatHours, formatTime, missingSetupLabel, qualificationLabel } from './shift-code';

/** One line of the legend: code, name, times, qualifications, a 24-hour bar and the hours, all as written. */
@Component({
  selector: 'app-shift-code-row',
  imports: [Icon],
  templateUrl: './shift-code-row.html',
  styleUrl: './shift-code-row.scss',
  host: {
    '[style.--cat]': 'color()',
    '[class.retired]': '!code().active',
    '[class.editable]': 'editable()',
  },
})
export class ShiftCodeRow {
  readonly code = input.required<ShiftCode>();
  readonly color = input.required<string>();
  /** Shows a pencil button (PDL only). */
  readonly editable = input(false);
  readonly edit = output<void>();

  protected readonly time1 = computed(() => range(this.code().start, this.code().end));
  protected readonly time2 = computed(() => range(this.code().start2, this.code().end2));
  /** "06:45 – 10:45 · 15:00 – 20:45" for a split shift, else just the one range */
  protected readonly times = computed(() => [this.time1(), this.time2()].filter(Boolean).join(' · '));
  protected readonly hours = computed(() => formatHours(this.code().hours));
  protected readonly segments = computed(() => codeSegments(this.code()));
  protected readonly qualifications = computed(() => (this.code().allowedQualifications ?? []).map(qualificationLabel));
  protected readonly missing = computed(() => missingSetupLabel(this.code().missingSetup ?? []));
}

/**
 * "06:15:00", "13:45:00" -> "06:15 – 13:45". Empty if the legend has no times, or start = end:
 * The legend writes e.g. 12:00–12:00 for entries without a time range (stored as written, not shown).
 */
export function range(start: string | null, end: string | null): string {
  return start && end && start !== end ? `${formatTime(start)} – ${formatTime(end)}` : '';
}
