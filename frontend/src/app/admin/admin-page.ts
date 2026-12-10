import { httpResource } from '@angular/common/http';
import { Component, computed, inject, signal } from '@angular/core';
import { CurrentUser } from '../auth/current-user';
import { fieldErrors } from '../employees/employee-api';
import { errorMessage } from '../shiftcodes/shift-code-api';
import {
  AdminApi,
  AdminHome,
  CreateHome,
  CreateHomeErrors,
  LOGIN_ROLES,
  LinkUser,
  LoginRole,
  keycloakIdProblem,
  validateCreateHome,
} from './admin-api';

/**
 * "Häuser" (role ADMIN, first-run setup): the homes of this installation with their number of logins,
 * "Haus anlegen" (name, address, Benutzer-ID of its first PDL) and "Login hinzufügen" per home (Benutzer-ID +
 * role). The Admin first creates the person in Keycloak with the same role; the Benutzer-ID is shown in
 * Keycloak and on the start page of a login without a home. No plan data is shown here.
 */
@Component({
  selector: 'app-admin-page',
  templateUrl: './admin-page.html',
  styleUrl: './admin-page.scss',
})
export class AdminPage {
  private readonly api = inject(AdminApi);
  protected readonly user = inject(CurrentUser);
  protected readonly homes = httpResource<AdminHome[]>(() => this.api.url);
  protected readonly roles = LOGIN_ROLES;

  protected readonly forbidden = computed(
    () => (this.homes.error() as { status?: number } | undefined)?.status === 403,
  );

  // --- "Haus anlegen"
  protected readonly newHome = signal<CreateHome>({ name: '', address: '', pdlKeycloakId: '' });
  protected readonly homeErrors = signal<CreateHomeErrors>({});
  protected readonly homeError = signal('');
  protected readonly creating = signal(false);

  // --- "Login hinzufügen" (one home at a time)
  protected readonly linkFor = signal<string | null>(null);
  protected readonly login = signal<LinkUser>({ keycloakId: '', role: 'WBL' });
  protected readonly loginErrors = signal<Partial<Record<keyof LinkUser, string>>>({});
  protected readonly loginError = signal('');
  protected readonly linking = signal(false);

  protected readonly notice = signal('');
  private noticeTimer?: ReturnType<typeof setTimeout>;

  protected setHome(field: keyof CreateHome, event: Event): void {
    const value = (event.target as HTMLInputElement).value;
    this.newHome.update((h) => ({ ...h, [field]: value }));
  }

  protected async createHome(): Promise<void> {
    const request = this.newHome();
    const errors = validateCreateHome(request);
    this.homeErrors.set(errors);
    this.homeError.set('');
    if (Object.keys(errors).length || this.creating()) return;
    this.creating.set(true);
    try {
      await this.api.create(request);
      this.newHome.set({ name: '', address: '', pdlKeycloakId: '' });
      this.homes.reload();
      this.showNotice(`Haus „${request.name.trim()}“ angelegt, PDL verknüpft`);
    } catch (error) {
      const fields = fieldErrors(error);
      if (fields.length) {
        this.homeErrors.set(Object.fromEntries(fields.map((f) => [f.field, f.message])));
      } else {
        this.homeError.set(errorMessage(error));
      }
    } finally {
      this.creating.set(false);
    }
  }

  protected openLink(homeId: string): void {
    this.linkFor.set(homeId);
    this.login.set({ keycloakId: '', role: 'WBL' });
    this.loginErrors.set({});
    this.loginError.set('');
  }

  protected closeLink(): void {
    this.linkFor.set(null);
  }

  protected setLoginId(event: Event): void {
    const keycloakId = (event.target as HTMLInputElement).value;
    this.login.update((l) => ({ ...l, keycloakId }));
  }

  protected setLoginRole(event: Event): void {
    const role = (event.target as HTMLSelectElement).value as LoginRole;
    this.login.update((l) => ({ ...l, role }));
  }

  protected async linkLogin(home: AdminHome): Promise<void> {
    const request = this.login();
    const problem = keycloakIdProblem(request.keycloakId);
    this.loginErrors.set(problem ? { keycloakId: problem } : {});
    this.loginError.set('');
    if (problem || this.linking()) return;
    this.linking.set(true);
    try {
      await this.api.link(home.id, request);
      this.linkFor.set(null);
      this.homes.reload();
      const role = LOGIN_ROLES.find((r) => r.value === request.role)?.label ?? request.role;
      this.showNotice(`${home.name}: Login als ${role} hinzugefügt`);
    } catch (error) {
      const fields = fieldErrors(error);
      if (fields.length) {
        this.loginErrors.set(Object.fromEntries(fields.map((f) => [f.field, f.message])));
      } else {
        this.loginError.set(errorMessage(error));
      }
    } finally {
      this.linking.set(false);
    }
  }

  protected since(createdAt: string): string {
    return new Intl.DateTimeFormat('de-DE', { dateStyle: 'medium' }).format(new Date(createdAt));
  }

  private showNotice(message: string): void {
    this.notice.set(message);
    clearTimeout(this.noticeTimer);
    this.noticeTimer = setTimeout(() => this.notice.set(''), 4000);
  }
}
