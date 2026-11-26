import { httpResource } from '@angular/common/http';
import { Component, computed, inject, input, output, signal } from '@angular/core';
import { CurrentUser } from '../auth/current-user';
import { Employee } from '../employees/employee';
import { Icon } from '../shared/icon';
import { APP_SETTINGS } from '../settings';
import { germanDate } from './rule-setting-form-model';
import { RuleTemplate, TemplateRule, ruleDetails } from './template-rule';
import { TemplateRuleForm } from './template-rule-form';

/** One line, already turned into display text. */
interface RuleLine {
  rule: TemplateRule;
  details: string;
  who: string;
  strength: string;
  dates: string;
}

/**
 * "Eigene Regeln": the rules the PDL added from templates, as valid on `date`
 * (GET /api/template-rules?date=). The PDL adds, changes (from a date) and ends them.
 */
@Component({
  selector: 'app-template-rules-section',
  imports: [TemplateRuleForm, Icon],
  templateUrl: './template-rules-section.html',
  styleUrl: './template-rules-section.scss',
})
export class TemplateRulesSection {
  readonly date = input.required<string>();
  /** Short confirmation for the page's toast. */
  readonly changed = output<string>();

  private readonly settings = inject(APP_SETTINGS);
  protected readonly user = inject(CurrentUser);
  protected readonly editing = signal<TemplateRule | 'new' | null>(null);

  protected readonly templates = httpResource<RuleTemplate[]>(() => `${this.settings.apiUrl}/rule-templates`);
  protected readonly rules = httpResource<TemplateRule[]>(() => ({
    url: `${this.settings.apiUrl}/template-rules`,
    params: { date: this.date() },
  }));
  /** Also inactive people, so a rule for someone who left still shows the name. */
  protected readonly employees = httpResource<Employee[]>(() => ({
    url: `${this.settings.apiUrl}/employees`,
    params: { includeInactive: 'true' },
  }));

  protected readonly lines = computed(() => {
    const byKey = new Map((this.templates.value() ?? []).map((t) => [t.template, t]));
    const names = new Map((this.employees.value() ?? []).map((e) => [e.id, e.name]));
    return (this.rules.value() ?? []).map(
      (r): RuleLine => ({
        rule: r,
        details: ruleDetails(r, byKey.get(r.template)),
        who: r.employeeId ? (names.get(r.employeeId) ?? 'eine Person') : 'Alle',
        strength: r.strength === 'HARD' ? 'Hart' : `Weich · Gewicht ${r.weight ?? '?'}`,
        dates: `seit ${germanDate(r.validFrom)}${r.validTo ? `, bis ${germanDate(r.validTo)}` : ''}`,
      }),
    );
  });

  protected onSaved(message: string): void {
    this.rules.reload();
    this.changed.emit(message);
  }
}
