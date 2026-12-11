import { httpResource } from '@angular/common/http';
import { Injectable, computed, inject } from '@angular/core';
import { APP_SETTINGS } from '../settings';

/** Response of GET /api/me (backend MeController.MeResponse). */
export interface Me {
  /** Keycloak user id ("sub"); the Admin links this id to a home. */
  userId?: string;
  username: string;
  name: string | null;
  email: string | null;
  roles: string[];
  /** The user's care home; null for users without a home (e.g. the provider's admin). */
  home?: { id: string; name: string } | null;
  /** May open months and set plan entries: PDL always, WBL when the PDL allowed it ("Plan bearbeiten"). */
  canEditPlan?: boolean;
}

/** The logged-in user, loaded once from GET /api/me. */
@Injectable({ providedIn: 'root' })
export class CurrentUser {
  private readonly settings = inject(APP_SETTINGS);
  private readonly me = httpResource<Me>(() => `${this.settings.apiUrl}/me`);

  readonly isLoading = this.me.isLoading;
  readonly hasError = computed(() => this.me.error() !== undefined);
  readonly name = computed(() => {
    const me = this.me.value();
    return me ? displayName(me) : '';
  });
  readonly firstName = computed(() => this.name().split(' ')[0] ?? '');
  readonly initials = computed(() => initials(this.name()));
  readonly role = computed(() => roleLabel(this.me.value()?.roles ?? []));
  readonly homeName = computed(() => this.me.value()?.home?.name ?? '');
  readonly userId = computed(() => this.me.value()?.userId ?? '');
  /** The provider's Admin: creates homes and links logins (GET/POST /api/admin/homes). */
  readonly isAdmin = computed(() => this.me.value()?.roles.includes('ADMIN') ?? false);
  /** Logged in without a home (the Admin, or a login not linked yet): the home's pages would only answer 403. */
  readonly withoutHome = computed(() => {
    const me = this.me.value();
    return !!me && !me.home;
  });
  /** Logged in, but the Admin has not linked this login to a home yet (the Admin himself never has one). */
  readonly waitsForHome = computed(() => {
    const me = this.me.value();
    return !!me && !me.home && !me.roles.includes('ADMIN');
  });
  /** PDL may change master data such as the shift-code legend (the backend checks this again). */
  readonly isPdl = computed(() => this.me.value()?.roles.includes('PDL') ?? false);
  /** Opening months and setting entries in the plan (the backend checks this again). */
  readonly canEditPlan = computed(() => {
    const me = this.me.value();
    return me ? (me.canEditPlan ?? me.roles.includes('PDL')) : false;
  });
  /** PDL and WBL may see the staff list (contract hours are personal data; the backend checks this again). */
  readonly canSeeEmployees = computed(() => {
    const roles = this.me.value()?.roles ?? [];
    return roles.includes('PDL') || roles.includes('WBL');
  });

  reload(): void {
    this.me.reload();
  }
}

export function displayName(me: Me): string {
  return me.name?.trim() || me.username;
}

export function initials(name: string): string {
  return name
    .split(/[\s.]+/)
    .filter(Boolean)
    .slice(0, 2)
    .map((part) => part[0].toUpperCase())
    .join('');
}

const ROLE_LABELS: Record<string, string> = {
  PDL: 'Pflegedienstleitung',
  WBL: 'Wohnbereichsleitung',
  ADMIN: 'Administration',
  MITARBEITER: 'Mitarbeiter/in',
};

/** Label of the most important role (order of ROLE_LABELS). */
export function roleLabel(roles: string[]): string {
  const key = Object.keys(ROLE_LABELS).find((r) => roles.includes(r));
  return key ? ROLE_LABELS[key] : '';
}
