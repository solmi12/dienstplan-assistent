import { Component, computed, input } from '@angular/core';
import { RouterLink } from '@angular/router';
import { formatDate } from '../employees/employee';
import { Names, RuleCheckResult, countKinds, groupViolations } from './violations';

/**
 * Rule-check result, usable also with hundreds of violations: one block per rule (with counts), inside
 * one line per person or station with the days. Each line opens to the single violations.
 * Small rules start open, big ones closed.
 */
@Component({
  selector: 'app-violation-list',
  imports: [RouterLink],
  templateUrl: './violation-list.html',
  styleUrl: './violation-list.scss',
})
export class ViolationList {
  readonly result = input.required<RuleCheckResult>();
  readonly names = input<Names>({ people: new Map(), stations: new Map() });
  /** The PDL gets links to the employee form (WBL could not change anything there). */
  readonly canFix = input(true);

  protected readonly groups = computed(() =>
    groupViolations(this.result().violations, this.names()),
  );
  protected readonly date = formatDate;
  /** hard without the questions, questions, soft */
  protected readonly kinds = computed(() => countKinds(this.result().violations));

  /** Rules with only a few lines are open from the start. */
  protected readonly openUpTo = 5;
}
