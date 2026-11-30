import {
  Component,
  ElementRef,
  computed,
  input,
  linkedSignal,
  output,
  signal,
  viewChild,
} from '@angular/core';

/** What a month already has: imported plan, a plan in planning, or nothing. */
export type MonthMark = 'CHOSEN' | 'PLANNING';

const MONTHS = ['Jan', 'Feb', 'Mär', 'Apr', 'Mai', 'Jun', 'Jul', 'Aug', 'Sep', 'Okt', 'Nov', 'Dez'];
const LONG = [
  'Januar',
  'Februar',
  'März',
  'April',
  'Mai',
  'Juni',
  'Juli',
  'August',
  'September',
  'Oktober',
  'November',
  'Dezember',
];

/** "importiert" / "in Planung" / '' */
export function markText(mark: MonthMark | undefined): string {
  return mark === 'CHOSEN' ? 'importiert' : mark === 'PLANNING' ? 'in Planung' : '';
}

/**
 * Month and year picker: a button with the chosen month opens a panel with ‹ year › and 12 month
 * buttons. Months that already have a plan are marked. Keyboard: arrows move between months (up/down
 * by a row of 3), Escape closes. Any month can be picked, with or without a plan.
 */
@Component({
  selector: 'app-month-picker',
  template: `
    <button
      #toggle
      type="button"
      class="toggle"
      [attr.aria-expanded]="open()"
      aria-haspopup="dialog"
      (click)="toggleOpen()"
    >
      <span class="label">Monat</span>
      <span class="value">{{ valueLabel() }}</span>
      @if (markText(marks()[value()]); as m) {
        <span class="mark" [attr.data-mark]="marks()[value()]">{{ m }}</span>
      }
    </button>
    @if (open()) {
      <div class="panel" role="dialog" aria-label="Monat wählen" (keydown.escape)="close()">
        <div class="year">
          <button
            type="button"
            class="arrow"
            (click)="shiftYear(-1)"
            [attr.aria-label]="'Jahr ' + (year() - 1)"
          >
            ‹
          </button>
          <span class="y" aria-live="polite">{{ year() }}</span>
          <button
            type="button"
            class="arrow"
            (click)="shiftYear(1)"
            [attr.aria-label]="'Jahr ' + (year() + 1)"
          >
            ›
          </button>
        </div>
        <div class="months" role="group" [attr.aria-label]="'Monate ' + year()">
          @for (m of months(); track m.month; let i = $index) {
            <button
              type="button"
              class="month"
              [attr.data-month]="m.month"
              [class.on]="m.month === value()"
              [class.today]="m.month === today()"
              [attr.data-mark]="m.mark ?? null"
              [attr.aria-pressed]="m.month === value()"
              [attr.aria-label]="m.long + ' ' + year() + (m.markText ? ', ' + m.markText : '')"
              (click)="choose(m.month)"
              (keydown)="onKey(i, $event)"
            >
              <span class="m">{{ m.short }}</span>
              @if (m.markText) {
                <span class="mark-text" aria-hidden="true">{{ m.markText }}</span>
              }
            </button>
          }
        </div>
      </div>
    }
  `,
  styleUrl: './month-picker.scss',
})
export class MonthPicker {
  /** "2026-12" */
  readonly value = input.required<string>();
  readonly marks = input<Record<string, MonthMark>>({});
  /** "2026-11": highlighted as the current month */
  readonly today = input('');
  readonly pick = output<string>();

  protected readonly open = signal(false);
  /** The year shown in the panel; opens on the value's year, the arrows only browse (the value stays). */
  protected readonly year = linkedSignal(() => Number(this.value().slice(0, 4)));
  private readonly toggle = viewChild.required<ElementRef<HTMLButtonElement>>('toggle');

  protected readonly markText = markText;
  protected readonly valueLabel = computed(() => {
    const [y, m] = this.value().split('-').map(Number);
    return `${LONG[m - 1]} ${y}`;
  });
  protected readonly months = computed(() =>
    MONTHS.map((short, i) => {
      const month = `${this.year()}-${String(i + 1).padStart(2, '0')}`;
      const mark = this.marks()[month];
      return { month, short, long: LONG[i], mark, markText: markText(mark) };
    }),
  );

  protected toggleOpen(): void {
    if (!this.open()) this.year.set(Number(this.value().slice(0, 4)));
    this.open.set(!this.open());
  }

  protected shiftYear(by: number): void {
    this.year.update((y) => y + by);
  }

  protected choose(month: string): void {
    this.pick.emit(month);
    this.close();
  }

  protected close(): void {
    this.open.set(false);
    this.toggle().nativeElement.focus();
  }

  /** Arrows move the focus in the 4 × 3 grid of months. */
  protected onKey(index: number, event: KeyboardEvent): void {
    const step = { ArrowLeft: -1, ArrowRight: 1, ArrowUp: -3, ArrowDown: 3 }[event.key];
    if (step === undefined) return;
    const next = index + step;
    if (next < 0 || next > 11) return;
    event.preventDefault();
    const panel = (event.target as HTMLElement).closest('.months');
    panel?.querySelectorAll<HTMLButtonElement>('button.month')[next]?.focus();
  }
}
