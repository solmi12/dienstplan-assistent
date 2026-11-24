import { IconName } from './shared/icon';

/** The main features of the app. Navigation, start page and placeholder pages read from this list. */
export interface Feature {
  path: string;
  icon: IconName;
  title: string;
  shortTitle: string;
  description: string;
  milestone: string;
}

export const FEATURES: Feature[] = [
  {
    path: 'ersatz',
    icon: 'replace',
    title: 'Ersatz finden',
    shortTitle: 'Ersatz',
    description: 'Bei einer Krankmeldung passende Vertretungen finden – sortiert und mit Begründung.',
    milestone: 'M4',
  },
  {
    path: 'regeln',
    icon: 'shield',
    title: 'Regelprüfung',
    shortTitle: 'Regeln',
    description: 'Dienstpläne auf Ruhezeiten, Fachkraftquote und Ihre eigenen Regeln prüfen.',
    milestone: 'M2',
  },
  {
    path: 'dienstplan',
    icon: 'calendar',
    title: 'Dienstplan',
    shortTitle: 'Plan',
    description: 'Den Monatsplan übersichtlich ansehen und Vorschläge vergleichen.',
    milestone: 'M5',
  },
];

export function findFeature(path: string): Feature | undefined {
  return FEATURES.find((f) => f.path === path);
}
