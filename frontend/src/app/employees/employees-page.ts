import { httpResource } from '@angular/common/http';
import { Component, computed, effect, inject, input, signal } from '@angular/core';
import { CurrentUser } from '../auth/current-user';
import { Icon } from '../shared/icon';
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
  activeDatesText,
} from './employee';
import { CanOnly, Preference, canOnlyLabel, preferenceLabel } from '../canonly/can-only';
import { CanOnlyReview } from '../canonly/can-only-review';
import { EmployeeForm } from './employee-form';
import { LoginsPanel } from '../logins/logins-panel';

/** One line of the list, with everything already turned into display text. */
interface EmployeeView {
  id: string;
  name: string;
  title: string;
  group: string;
  building: string;
  buildingName: string;
  /** "kann nur Früh", or '' without a restriction */
  canOnly: string;
  /** a suggestion from the import that the PDL has not confirmed yet */
  canOnlyOpen: boolean;
  /** "lieber Spät", or '' */
  likes: string;
  likesOpen: boolean;
  /** Codes of the stations the person also works in, e.g. "NB" */
  also: string;
  contract: string;
  contractDates: string;
  missing: string[];
  active: boolean;
  /** "ab 01.02.2027", "bis 31.03.2027", "ausgeschieden am …", or '' */
  dates: string;
  /** The person as loaded, for the edit panel */
  source: Employee;
}

/** The staff of the user's home (GET /api/employees). PDL and WBL see it; the PDL can also add and change people. */
@Component({
  selector: 'app-employees-page',
  imports: [EmployeeForm, Icon, CanOnlyReview, LoginsPanel],
  templateUrl: './employees-page.html',
  styleUrl: './employees-page.scss',
})
export class EmployeesPage {
  private readonly settings = inject(APP_SETTINGS);
  protected readonly user = inject(CurrentUser);
  /** The person in the edit panel: a person, 'new', or null (panel closed). */
  protected readonly editing = signal<Employee | 'new' | null>(null);
  /** Short confirmation after a change ("Muster, Anna gespeichert"). */
  protected readonly notice = signal('');
  private noticeTimer?: ReturnType<typeof setTimeout>;

  /**
   * ?person=<id> (link from a rule check, e.g. "Gruppe festlegen"): opens that person's form once
   * the list is loaded. Only once, so closing the form does not open it again.
   */
  readonly person = input<string>();
  private personOpened = false;

  protected readonly showInactive = signal(false);
  protected readonly search = signal('');

  protected readonly employees = httpResource<Employee[]>(() => {
    const params: Record<string, string> = {};
    if (this.showInactive()) params['includeInactive'] = 'true';
    return { url: `${this.settings.apiUrl}/employees`, params };
  });
  /** Also inactive stations, so a person's old home station still shows its code. */
  protected readonly buildings = httpResource<Building[]>(() => ({
    url: `${this.settings.apiUrl}/buildings`,
    params: { includeInactive: 'true' },
  }));

  constructor() {
    effect(() => {
      const id = this.person();
      const list = this.employees.hasValue() ? this.employees.value() : undefined;
      if (!id || !list || this.personOpened || !this.user.isPdl()) return;
      const e = list.find((x) => x.id === id);
      if (e) {
        this.personOpened = true;
        this.editing.set(e);
      }
    });
  }

  /** "Kann nur" of all active people (no entry = can work everything). */
  protected readonly canOnly = httpResource<CanOnly[]>(() => `${this.settings.apiUrl}/can-only`);
  /** "Lieber" of all active people (shown and used by the planner, not in the rule check). */
  protected readonly likes = httpResource<Preference[]>(() => `${this.settings.apiUrl}/likes`);
  protected readonly likesById = computed(
    () => new Map((this.likes.hasValue() ? this.likes.value() : []).map((c) => [c.employeeId, c])),
  );
  protected readonly canOnlyById = computed(
    () =>
      new Map((this.canOnly.hasValue() ? this.canOnly.value() : []).map((c) => [c.employeeId, c])),
  );

  /** 403 = the user is neither PDL nor WBL. */
  protected readonly forbidden = computed(
    () => (this.employees.error() as { status?: number })?.status === 403,
  );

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
        also: (e.otherBuildingIds ?? []).map((id) => byId.get(id)?.code ?? '?').join(', '),
        contract: e.contract ? `${e.contract.name} · ${contractHours(e.contract)}` : '',
        contractDates: e.contract ? contractDates(e.contract, today) : '',
        missing: missingSetupLabels(e.missingSetup ?? []),
        active: e.active,
        dates: activeDatesText(e, today),
        canOnly: this.canOnlyById().has(e.id)
          ? canOnlyLabel(this.canOnlyById().get(e.id)!.shifts)
          : '',
        canOnlyOpen: this.canOnlyById().get(e.id)?.confirmed === false,
        likes: this.likesById().has(e.id)
          ? preferenceLabel('LIKES', this.likesById().get(e.id)!.shifts)
          : '',
        likesOpen: this.likesById().get(e.id)?.confirmed === false,
        source: e,
      };
    });
  });

  protected readonly rows = computed(() =>
    this.all().filter((e) => matchesSearch(e, this.search())),
  );
  /** How many people still need a group or contract from the PDL (whole list, not only the search hits). */
  protected readonly needSetup = computed(
    () => this.all().filter((e) => e.missing.length > 0).length,
  );

  protected onCanOnlyChanged(message: string): void {
    this.canOnly.reload();
    this.showNotice(message);
  }

  protected onLikesChanged(message: string): void {
    this.likes.reload();
    this.showNotice(message);
  }

  protected onSaved(message: string): void {
    this.employees.reload();
    this.showNotice(message);
  }

  private showNotice(message: string): void {
    this.notice.set(message);
    clearTimeout(this.noticeTimer);
    this.noticeTimer = setTimeout(() => this.notice.set(''), 4000);
  }

  protected setSearch(event: Event): void {
    this.search.set((event.target as HTMLInputElement).value);
  }

  protected toggleInactive(event: Event): void {
    this.showInactive.set((event.target as HTMLInputElement).checked);
  }
}
