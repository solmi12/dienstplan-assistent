import { httpResource } from '@angular/common/http';
import { Component, computed, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { CurrentUser } from '../auth/current-user';
import { Building } from '../employees/employee';
import { RulesTabs } from '../rules/rules-tabs';
import { Icon } from '../shared/icon';
import { APP_SETTINGS } from '../settings';
import { StationForm } from './station-form';

/**
 * The stations of the home (GET /api/buildings; technical name "building", shown as "Station").
 * PDL and WBL see them; the PDL adds, renames, deactivates and activates them.
 */
@Component({
  selector: 'app-stations-page',
  imports: [RouterLink, RulesTabs, StationForm, Icon],
  templateUrl: './stations-page.html',
  styleUrl: './stations-page.scss',
})
export class StationsPage {
  private readonly settings = inject(APP_SETTINGS);
  protected readonly user = inject(CurrentUser);
  protected readonly editing = signal<Building | 'new' | null>(null);
  protected readonly notice = signal('');
  private noticeTimer?: ReturnType<typeof setTimeout>;

  protected readonly showInactive = signal(false);
  protected readonly stations = httpResource<Building[]>(() => {
    const params: Record<string, string> = {};
    if (this.showInactive()) params['includeInactive'] = 'true';
    return { url: `${this.settings.apiUrl}/buildings`, params };
  });
  protected readonly forbidden = computed(() => (this.stations.error() as { status?: number })?.status === 403);
  /** Active stations still without staffing numbers. */
  protected readonly missingStaffing = computed(
    () => (this.stations.value() ?? []).filter((s) => s.active && s.staffingMissing).length,
  );

  protected toggleInactive(event: Event): void {
    this.showInactive.set((event.target as HTMLInputElement).checked);
  }

  protected onSaved(message: string): void {
    this.stations.reload();
    this.notice.set(message);
    clearTimeout(this.noticeTimer);
    this.noticeTimer = setTimeout(() => this.notice.set(''), 4000);
  }
}
