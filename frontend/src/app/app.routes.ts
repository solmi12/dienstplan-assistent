import { Routes } from '@angular/router';
import { FEATURES } from './features';
import { Home } from './pages/home/home';
import { ComingSoon } from './pages/coming-soon/coming-soon';
import { EmployeesPage } from './employees/employees-page';
import { RuleSettingsPage } from './rules/rule-settings-page';
import { StaffingPage } from './rules/staffing-page';
import { ShiftCodesPage } from './shiftcodes/shift-codes-page';

const APP = 'Dienstplan-Assistent';

export const routes: Routes = [
  { path: '', component: Home, title: `Übersicht · ${APP}` },
  { path: 'regeln', component: RuleSettingsPage, title: `Regeln · ${APP}` },
  { path: 'regeln/besetzung', component: StaffingPage, title: `Besetzung · ${APP}` },
  { path: 'mitarbeitende', component: EmployeesPage, title: `Mitarbeitende · ${APP}` },
  { path: 'schichtcodes', component: ShiftCodesPage, title: `Schichtcodes · ${APP}` },
  // One placeholder route per planned feature; replaced by the real page when it is built.
  ...FEATURES.map((f) => ({
    path: f.path,
    component: ComingSoon,
    title: `${f.title} · ${APP}`,
    data: { feature: f.path },
  })),
  { path: '**', redirectTo: '' },
];
