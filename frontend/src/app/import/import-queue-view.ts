import { Component, computed, input, output } from '@angular/core';
import { RouterLink } from '@angular/router';
import { countKinds } from '../rulecheck/violations';
import {
  QueueItem,
  duplicateMonths,
  importable,
  itemMonthLabel,
  monthOf,
  startBlocker,
} from './import-queue';

/**
 * Multi-file import, before and after the run:
 * - "order": the files sorted by month (oldest first), a month input for files without one,
 *   files that cannot be imported, and "Import starten";
 * - "summary": per file what was created and skipped, and the rule-check counts.
 */
@Component({
  selector: 'app-import-queue-view',
  imports: [RouterLink],
  templateUrl: './import-queue-view.html',
  styleUrl: './import-queue-view.scss',
})
export class ImportQueueView {
  readonly items = input.required<QueueItem[]>();
  readonly mode = input.required<'order' | 'summary'>();
  readonly monthChange = output<{ key: number; month: string }>();
  readonly remove = output<number>();
  readonly start = output<void>();
  readonly restart = output<void>();

  protected readonly label = itemMonthLabel;
  protected readonly monthOf = monthOf;
  protected readonly twice = computed(() => duplicateMonths(this.items()));
  protected readonly blocker = computed(() => startBlocker(this.items()));
  protected readonly count = computed(() => importable(this.items()).length);
  protected readonly done = computed(() => this.items().filter((i) => i.status === 'done'));
  protected readonly totals = computed(() => {
    const done = this.done();
    const sum = (f: (i: QueueItem) => number) => done.reduce((n, i) => n + f(i), 0);
    return {
      employees: sum((i) => i.result!.created.employees.length),
      // questions to confirm ("Gruppe fehlt", "kann nur" not confirmed) are not counted as hard
      hard: sum((i) => this.kinds(i).hard),
      ask: sum((i) => this.kinds(i).ask),
      soft: sum((i) => this.kinds(i).soft),
    };
  });

  /** Per imported month: hard errors without the questions to confirm, and the questions. */
  protected kinds(item: QueueItem): { hard: number; ask: number; soft: number } {
    const r = item.result!.ruleCheck;
    const ask = countKinds(r.violations).ask;
    return { hard: r.hardCount - ask, ask, soft: r.softCount };
  }

  protected setMonth(item: QueueItem, event: Event): void {
    this.monthChange.emit({ key: item.key, month: (event.target as HTMLInputElement).value });
  }

  protected statusLabel(item: QueueItem): string {
    if (item.problem) return 'nicht importierbar';
    return {
      waiting: 'nicht importiert',
      done: 'importiert',
      skipped: 'übersprungen',
      cancelled: 'abgebrochen',
    }[item.status];
  }
}
