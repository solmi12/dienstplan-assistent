import { Routes } from '@angular/router';
import { FEATURES } from './features';
import { Home } from './pages/home/home';
import { ComingSoon } from './pages/coming-soon/coming-soon';

const APP = 'Dienstplan-Assistent';
/** Features with a real page (their placeholder route is left out). */
const BUILT = ['ersatz', 'regeln', 'dienstplan'];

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
    path: 'regeln/soll',
    loadComponent: () => import('./rules/soll-page').then((m) => m.SollPage),
    title: `Soll-Stunden · ${APP}`,
  },
  {
    path: 'ersatz',
    loadComponent: () => import('./replacement/replacement-page').then((m) => m.ReplacementPage),
    title: `Ersatz finden · ${APP}`,
  },
  {
    path: 'dienstplan',
    loadComponent: () => import('./plan/plan-page').then((m) => m.PlanPage),
    title: `Dienstplan · ${APP}`,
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
  {
    path: 'admin',
    loadComponent: () => import('./admin/admin-page').then((m) => m.AdminPage),
    title: `Häuser · ${APP}`,
  },
  // One placeholder route per planned feature that has no page yet (built ones are matched above).
  ...FEATURES.filter((f) => !BUILT.includes(f.path)).map((f) => ({
    path: f.path,
    component: ComingSoon,
    title: `${f.title} · ${APP}`,
    data: { feature: f.path },
  })),
  { path: '**', redirectTo: '' },
];
