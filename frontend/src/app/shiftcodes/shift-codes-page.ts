import { httpResource } from '@angular/common/http';
import { Component, computed, inject, signal } from '@angular/core';
import { APP_SETTINGS } from '../settings';
import { ShiftCode, groupByCategory, todayIso } from './shift-code';
import { ShiftCodeRow } from './shift-code-row';

/** The shift-code legend of the user's home (GET /api/shift-codes?date=), read-only. */
@Component({
  selector: 'app-shift-codes-page',
  imports: [ShiftCodeRow],
  templateUrl: './shift-codes-page.html',
  styleUrl: './shift-codes-page.scss',
})
export class ShiftCodesPage {
  private readonly settings = inject(APP_SETTINGS);

  protected readonly date = signal(todayIso());
  protected readonly codes = httpResource<ShiftCode[]>(() => ({
    url: `${this.settings.apiUrl}/shift-codes`,
    params: { date: this.date() },
  }));
  protected readonly groups = computed(() => groupByCategory(this.codes.value() ?? []));

  protected setDate(event: Event): void {
    const value = (event.target as HTMLInputElement).value;
    if (value) this.date.set(value); // ignore an emptied field
  }
}
