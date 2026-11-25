import { httpResource } from '@angular/common/http';
import { Component, computed, inject, signal } from '@angular/core';
import { APP_SETTINGS } from '../settings';
import { todayIso } from '../shiftcodes/shift-code';
import {
  Building,
  Employee,
  contractDates,
  contractHours,
  groupLabel,
  matchesSearch,
  missingSetupLabels,
} from './employee';

/** One line of the list, with everything already turned into display text. */
interface EmployeeView {
  id: string;
  name: string;
  title: string;
  group: string;
  building: string;
  buildingName: string;
  contract: string;
  contractDates: string;
  missing: string[];
  active: boolean;
}

/** The staff of the user's home (GET /api/employees), read-only for now. PDL and WBL only. */
@Component({
  selector: 'app-employees-page',
  templateUrl: './employees-page.html',
  styleUrl: './employees-page.scss',
})
export class EmployeesPage {
  private readonly settings = inject(APP_SETTINGS);

  protected readonly showInactive = signal(false);
  protected readonly search = signal('');

  protected readonly employees = httpResource<Employee[]>(() => {
    const params: Record<string, string> = {};
    if (this.showInactive()) params['includeInactive'] = 'true';
    return { url: `${this.settings.apiUrl}/employees`, params };
  });
  protected readonly buildings = httpResource<Building[]>(() => `${this.settings.apiUrl}/buildings`);

  /** 403 = the user is neither PDL nor WBL. */
  protected readonly forbidden = computed(() => (this.employees.error() as { status?: number })?.status === 403);

  private readonly all = computed(() => {
    const byId = new Map((this.buildings.value() ?? []).map((b) => [b.id, b]));
    const today = todayIso();
    return (this.employees.value() ?? []).map((e): EmployeeView => {
      const b = e.homeBuildingId ? byId.get(e.homeBuildingId) : undefined;
      return {
        id: e.id,
        name: e.name,
        title: e.title ?? '',
        group: groupLabel(e.group),
        building: b?.code ?? '',
        buildingName: b?.name ?? '',
        contract: e.contract ? `${e.contract.name} · ${contractHours(e.contract)}` : '',
        contractDates: e.contract ? contractDates(e.contract, today) : '',
        missing: missingSetupLabels(e.missingSetup ?? []),
        active: e.active,
      };
    });
  });

  protected readonly rows = computed(() => this.all().filter((e) => matchesSearch(e, this.search())));
  /** How many people still need a group or contract from the PDL (whole list, not only the search hits). */
  protected readonly needSetup = computed(() => this.all().filter((e) => e.missing.length > 0).length);

  protected setSearch(event: Event): void {
    this.search.set((event.target as HTMLInputElement).value);
  }

  protected toggleInactive(event: Event): void {
    this.showInactive.set((event.target as HTMLInputElement).checked);
  }
}
