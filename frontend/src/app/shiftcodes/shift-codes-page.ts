import { httpResource } from '@angular/common/http';
import { Component, computed, inject, signal } from '@angular/core';
import { CurrentUser } from '../auth/current-user';
import { Icon } from '../shared/icon';
import { APP_SETTINGS } from '../settings';
import { ShiftCode, groupByCategory, todayIso } from './shift-code';
import { ShiftCodeForm } from './shift-code-form';
import { ShiftCodeRow } from './shift-code-row';

/** The shift-code legend of the user's home (GET /api/shift-codes?date=). The PDL can also change it. */
@Component({
  selector: 'app-shift-codes-page',
  imports: [ShiftCodeRow, ShiftCodeForm, Icon],
  templateUrl: './shift-codes-page.html',
  styleUrl: './shift-codes-page.scss',
})
export class ShiftCodesPage {
  private readonly settings = inject(APP_SETTINGS);
  protected readonly user = inject(CurrentUser);
  /** The code in the edit panel: a code, 'new', or null (panel closed). */
  protected readonly editing = signal<ShiftCode | 'new' | null>(null);
  /** Short confirmation after a change ("F6 gespeichert"). */
  protected readonly notice = signal('');
  private noticeTimer?: ReturnType<typeof setTimeout>;

  protected readonly date = signal(todayIso());
  protected readonly showRetired = signal(false);
  protected readonly codes = httpResource<ShiftCode[]>(() => {
    const params: Record<string, string> = { date: this.date() };
    if (this.showRetired()) params['includeRetired'] = 'true';
    return { url: `${this.settings.apiUrl}/shift-codes`, params };
  });
  protected readonly groups = computed(() => groupByCategory(this.codes.value() ?? []));
  /** How many codes still have fields the PDL has to set. */
  protected readonly needSetup = computed(() => (this.codes.value() ?? []).filter((c) => c.needsSetup).length);

  protected setDate(event: Event): void {
    const value = (event.target as HTMLInputElement).value;
    if (value) this.date.set(value); // ignore an emptied field
  }

  protected onSaved(message: string): void {
    this.codes.reload();
    this.notice.set(message);
    clearTimeout(this.noticeTimer);
    this.noticeTimer = setTimeout(() => this.notice.set(''), 4000);
  }

  protected toggleRetired(event: Event): void {
    this.showRetired.set((event.target as HTMLInputElement).checked);
  }
}
