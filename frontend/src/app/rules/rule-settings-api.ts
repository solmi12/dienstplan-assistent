import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { APP_SETTINGS } from '../settings';
import { RuleSetting, Strength } from './rule-setting';

/** A change of one rule from a date on (backend RuleSettingRequest). */
export interface RuleSettingRequest {
  active: boolean;
  /** Needed for a RULE, ignored for a SWITCH */
  strength: Strength | null;
  /** 1–5, needed when SOFT */
  weight: number | null;
  /** Needed for rules with a number, else ignored */
  hours: number | null;
  /** Only for PREFERENCE_LEARNING (kind LEARNING): 1–100, likes below only */
  onlyPercent?: number;
  likesPercent?: number;
  /** Only for PREFERENCE_LEARNING: ≥ 1, or null = "nicht festgelegt" (no minimum) */
  minShifts?: number | null;
  /** Only for WEEKENDS: whole numbers ≥ 0 */
  minFreeWeekends?: number;
  minWorkedWeekends?: number;
  /** "YYYY-MM-DD"; the setting before ends the day before */
  validFrom: string;
}

/**
 * GET /api/rule-settings/PREFERENCE_LEARNING/suggestion: minimum care shifts suggested from the imports
 * (average per person and imported month); null = no suggestion (e.g. nothing imported).
 */
export interface LearningSuggestion {
  months: string[];
  minShifts: number | null;
}

/** Changes to the rule catalogue. Only role PDL; the backend refuses everyone else. */
@Injectable({ providedIn: 'root' })
export class RuleSettingsApi {
  private readonly http = inject(HttpClient);
  private readonly url = `${inject(APP_SETTINGS).apiUrl}/rule-settings`;

  learningSuggestion(): Promise<LearningSuggestion> {
    return firstValueFrom(this.http.get<LearningSuggestion>(`${this.url}/PREFERENCE_LEARNING/suggestion`));
  }

  change(type: string, request: RuleSettingRequest): Promise<RuleSetting> {
    return firstValueFrom(
      this.http.put<RuleSetting>(`${this.url}/${encodeURIComponent(type)}`, request),
    );
  }
}
