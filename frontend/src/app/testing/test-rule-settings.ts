import { RuleSetting } from '../rules/rule-setting';

/** A rule as the backend sends it by default (REST_TIME, 11 h = ArbZG); override any field. */
export function ruleSetting(overrides: Partial<RuleSetting>): RuleSetting {
  return {
    type: 'REST_TIME',
    label: 'Ruhezeit zwischen zwei Diensten',
    kind: 'RULE',
    active: true,
    strength: 'HARD',
    weight: null,
    hours: 11,
    lawHours: 11,
    validFrom: null,
    isDefault: true,
    ...overrides,
  };
}

/** A rule without a number. */
export const groupRule = (o: Partial<RuleSetting> = {}) =>
  ruleSetting({ type: 'ALLOWED_GROUP', label: 'Dienst nur für erlaubte Gruppen', hours: null, lawHours: null, ...o });

/** A switch (only on/off). */
export const azubiSwitch = (o: Partial<RuleSetting> = {}) =>
  ruleSetting({
    type: 'AZUBI_COUNTS_AS_HELFER',
    label: 'Azubi zählt als Helfer',
    kind: 'SWITCH',
    strength: null,
    hours: null,
    lawHours: null,
    ...o,
  });

/** The weekend rule (free and worked weekends per month), backend defaults 1 and 1. */
export const weekendsRule = (o: Partial<RuleSetting> = {}) =>
  ruleSetting({
    type: 'WEEKENDS',
    label: 'Wochenenden: frei und gearbeitet',
    hours: null,
    lawHours: null,
    minFreeWeekends: 1,
    minWorkedWeekends: 1,
    ...o,
  });
