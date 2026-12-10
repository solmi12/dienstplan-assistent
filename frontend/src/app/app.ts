import { Component, computed, inject } from '@angular/core';
import { NgTemplateOutlet } from '@angular/common';
import { RouterLink, RouterLinkActive, RouterOutlet } from '@angular/router';
import { CurrentUser } from './auth/current-user';
import { APP_SETTINGS } from './settings';
import { UserCard } from './auth/user-card';
import { FEATURES } from './features';
import { Icon, IconName } from './shared/icon';

interface NavItem {
  path: string;
  icon: IconName;
  label: string;
  shortLabel: string;
}

@Component({
  imports: [NgTemplateOutlet, RouterOutlet, RouterLink, RouterLinkActive, Icon, UserCard],
  selector: 'app-root',
  styleUrl: './app.scss',
  templateUrl: './app.html',
})
export class App {
  protected readonly appName = 'Dienstplan-Assistent';

  private readonly user = inject(CurrentUser);
  /** Only the developer config.json says "dev"; a home's installation shows no chip. */
  protected readonly isDev = inject(APP_SETTINGS).environment === 'dev';

  /** The staff list only for PDL and WBL, the import only for the PDL, "Häuser" only for the Admin (others would get 403). */
  protected readonly nav = computed<NavItem[]>(() => [
    { path: '/', icon: 'home', label: 'Übersicht', shortLabel: 'Übersicht' },
    ...this.homePages(),
    ...(this.user.isAdmin()
      ? [{ path: '/admin', icon: 'home' as const, label: 'Häuser', shortLabel: 'Häuser' }]
      : []),
  ]);

  /** The pages of a home; none for a login without a home (the Admin, or not linked yet: they would get 403). */
  private homePages(): NavItem[] {
    if (this.user.withoutHome()) return [];
    return [
      ...FEATURES.map((f) => ({
        path: '/' + f.path,
        icon: f.icon,
        label: f.title,
        shortLabel: f.shortTitle,
      })),
      ...(this.user.isPdl()
        ? [
            {
              path: '/import',
              icon: 'upload' as const,
              label: 'Plan importieren',
              shortLabel: 'Import',
            },
          ]
        : []),
      ...(this.user.canSeeEmployees()
        ? [
            {
              path: '/mitarbeitende',
              icon: 'users' as const,
              label: 'Mitarbeitende',
              shortLabel: 'Team',
            },
          ]
        : []),
      { path: '/schichtcodes', icon: 'clock', label: 'Schichtcodes', shortLabel: 'Codes' },
    ];
  }
}
