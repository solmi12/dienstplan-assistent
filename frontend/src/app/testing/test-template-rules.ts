import { RuleTemplate, TemplateRule } from '../rules/template-rule';

/** Templates as the backend sends them (one per kind of field); suggestions only where the backend gives one. */
export const TEST_TEMPLATES: RuleTemplate[] = [
  { template: 'MAX_DAYS_IN_ROW', label: 'Max. Tage am Stück', param: 'COUNT', countLabel: 'Tage', minCount: 1, suggestedCount: 6, suggestedStrength: 'SOFT' },
  { template: 'FREE_DAYS_AFTER_NIGHTS', label: 'Freie Tage nach Nachtdiensten', param: 'COUNT', countLabel: 'Tage', minCount: 1, suggestedCount: null, suggestedStrength: null },
  { template: 'NEVER_ON_WEEKDAYS', label: 'Nie an Wochentagen', param: 'WEEKDAYS', countLabel: null, minCount: null, suggestedCount: null, suggestedStrength: null },
  { template: 'NOT_NEXT_DAY', label: 'Nach Dienst X nicht Dienst Y am nächsten Tag', param: 'SHIFTS', countLabel: null, minCount: null, suggestedCount: null, suggestedStrength: null },
];

/** A rule the PDL added; override any field. */
export function templateRule(overrides: Partial<TemplateRule>): TemplateRule {
  return {
    id: 'r1',
    template: 'MAX_DAYS_IN_ROW',
    label: 'Max. Tage am Stück',
    employeeId: null,
    count: 6,
    weekdays: [],
    after: null,
    next: null,
    strength: 'SOFT',
    weight: 3,
    validFrom: '2026-12-01',
    validTo: null,
    ...overrides,
  };
}
