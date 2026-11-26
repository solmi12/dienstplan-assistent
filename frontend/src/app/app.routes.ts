import { Routes } from '@angular/router';
import { FEATURES } from './features';
import { Home } from './pages/home/home';
import { ComingSoon } from './pages/coming-soon/coming-soon';

const APP = 'Dienstplan-Assistent';

/**
 * The feature pages are loaded only when opened (loadComponent), so the first download stays small.
 * The start page and the placeholder are part of the first download.
 */
export const routes: Routes = [
  { path: '', component: Home, title: `Übersicht · ${APP}` },
  {
    path: 'regeln',
    loadComponent: () => import('./rules/rule-settings-page').then((m) => m.RuleSettingsPage),
    title: `Regeln · ${APP}`,
  },
  {
    path: 'regeln/besetzung',
    loadComponent: () => import('./rules/staffing-page').then((m) => m.StaffingPage),
    title: `Besetzung · ${APP}`,
  },
  {
    path: 'regeln/stationen',
    loadComponent: () => import('./stations/stations-page').then((m) => m.StationsPage),
    title: `Stationen · ${APP}`,
  },
  {
    path: 'import',
    loadComponent: () => import('./import/import-page').then((m) => m.ImportPage),
    title: `Import · ${APP}`,
  },
  {
    path: 'mitarbeitende',
    loadComponent: () => import('./employees/employees-page').then((m) => m.EmployeesPage),
    title: `Mitarbeitende · ${APP}`,
  },
  {
    path: 'schichtcodes',
    loadComponent: () => import('./shiftcodes/shift-codes-page').then((m) => m.ShiftCodesPage),
    title: `Schichtcodes · ${APP}`,
  },
  // One placeholder route per planned feature; replaced by the real page when it is built.
  ...FEATURES.map((f) => ({
    path: f.path,
    component: ComingSoon,
    title: `${f.title} · ${APP}`,
    data: { feature: f.path },
  })),
  { path: '**', redirectTo: '' },
];
