import { httpResource } from '@angular/common/http';
import { NgTemplateOutlet } from '@angular/common';
import { Component, computed, inject, signal } from '@angular/core';
import { CurrentUser } from '../auth/current-user';
import { Icon } from '../shared/icon';
import { APP_SETTINGS } from '../settings';
import { todayIso } from '../shiftcodes/shift-code';
import { RuleSetting, differsFromLaw, hasWeekends, hoursText, learningText, strengthText, takesHours, usesStaffingNumbers, weekendsText } from './rule-setting';
import { RuleSettingForm } from './rule-setting-form';
import { RulesTabs } from './rules-tabs';
import { TemplateRulesSection } from './template-rules-section';
import { RouterLink } from '@angular/router';
import { germanDate } from './rule-setting-form-model';

/** One card, with everything already turned into display text. */
interface RuleView {
  setting: RuleSetting;
  strength: string;
  hours: string;
  law: string;
  differs: boolean;
  since: string;
  staffing: boolean;
  /** LEARNING: "Kann nur ab 80 % · …", else '' */
  learning: string;
  /** WEEKENDS: "mind. 1 frei · mind. 1 gearbeitet", else '' */
  weekends: string;
}

/**
 * The rule catalogue of the home as it applies on a day (GET /api/rule-settings?date=).
 * PDL and WBL see it; the PDL changes a rule from a date on.
 */
@Component({
  selector: 'app-rule-settings-page',
  imports: [NgTemplateOutlet, RouterLink, RuleSettingForm, RulesTabs, TemplateRulesSection, Icon],
  templateUrl: './rule-settings-page.html',
  styleUrl: './rule-settings-page.scss',
})
export class RuleSettingsPage {
  private readonly settings = inject(APP_SETTINGS);
  protected readonly user = inject(CurrentUser);
  protected readonly editing = signal<RuleSetting | null>(null);
  protected readonly notice = signal('');
  private noticeTimer?: ReturnType<typeof setTimeout>;

  protected readonly date = signal(todayIso());
  protected readonly rules = httpResource<RuleSetting[]>(() => ({
    url: `${this.settings.apiUrl}/rule-settings`,
    params: { date: this.date() },
  }));
  protected readonly forbidden = computed(() => (this.rules.error() as { status?: number })?.status === 403);

  private readonly views = computed(() =>
    (this.rules.value() ?? []).map(
      (s): RuleView => ({
        setting: s,
        strength: strengthText(s),
        hours: takesHours(s) && s.hours == null ? 'Stunden nicht festgelegt' : hoursText(s.hours),
        law: hoursText(s.lawHours),
        differs: differsFromLaw(s),
        since: s.isDefault || !s.validFrom ? 'Standard' : `geändert ab ${germanDate(s.validFrom)}`,
        staffing: usesStaffingNumbers(s.type),
        learning: s.kind === 'LEARNING' ? learningText(s) : '',
        weekends: hasWeekends(s) ? weekendsText(s) : '',
      }),
    ),
  );
  protected readonly checks = computed(() => this.views().filter((v) => v.setting.kind === 'RULE'));
  protected readonly switches = computed(() => this.views().filter((v) => v.setting.kind === 'SWITCH'));
  protected readonly learning = computed(() => this.views().filter((v) => v.setting.kind === 'LEARNING'));
  protected readonly weights = computed(() => this.views().filter((v) => v.setting.kind === 'WEIGHT'));

  protected setDate(event: Event): void {
    const value = (event.target as HTMLInputElement).value;
    if (value) this.date.set(value);
  }

  /** After a change in the catalogue; `reload` = false when the change was in "Eigene Regeln". */
  protected onSaved(message: string, reload = true): void {
    if (reload) this.rules.reload();
    this.notice.set(message);
    clearTimeout(this.noticeTimer);
    this.noticeTimer = setTimeout(() => this.notice.set(''), 4000);
  }
}
