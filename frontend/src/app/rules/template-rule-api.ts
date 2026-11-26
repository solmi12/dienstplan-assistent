import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { APP_SETTINGS } from '../settings';
import { Strength } from './rule-setting';
import { StaffingShift } from './staffing';
import { TemplateRule, Weekday } from './template-rule';

/** A new rule, or a new version of one from validFrom on. Only what the template needs is filled. */
export interface TemplateRuleRequest {
  template: string;
  /** null = everybody */
  employeeId: string | null;
  count: number | null;
  weekdays: Weekday[] | null;
  after: StaffingShift | null;
  next: StaffingShift | null;
  strength: Strength;
  /** 1–5, only when SOFT */
  weight: number | null;
  validFrom: string;
}

/** Changes to the PDL's own rules. Only role PDL; the backend refuses everyone else. */
@Injectable({ providedIn: 'root' })
export class TemplateRuleApi {
  private readonly http = inject(HttpClient);
  private readonly url = `${inject(APP_SETTINGS).apiUrl}/template-rules`;

  create(request: TemplateRuleRequest): Promise<TemplateRule> {
    return firstValueFrom(this.http.post<TemplateRule>(this.url, request));
  }

  /** From validFrom on; the version before ends the day before (same date = change that version). */
  change(id: string, request: TemplateRuleRequest): Promise<TemplateRule> {
    return firstValueFrom(this.http.put<TemplateRule>(`${this.url}/${id}`, request));
  }

  /** The rule applies until lastDay, then no more. */
  end(id: string, lastDay: string): Promise<TemplateRule> {
    return firstValueFrom(this.http.post<TemplateRule>(`${this.url}/${id}/end`, { lastDay }));
  }
}
