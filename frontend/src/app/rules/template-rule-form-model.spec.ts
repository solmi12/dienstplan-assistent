import { TEST_TEMPLATES, templateRule } from '../testing/test-template-rules';
import { ruleDetails } from './template-rule';
import { TemplateRuleFormValue, formValueFrom, mapServerErrors, toRequest, validateForm } from './template-rule-form-model';

const [maxDays, freeAfterNights, neverOn, notNext] = TEST_TEMPLATES;
const DAY = '2026-12-01';
const value = (o: Partial<TemplateRuleFormValue> = {}): TemplateRuleFormValue => ({
  ...formValueFrom(maxDays, null, DAY),
  ...o,
});

describe('formValueFrom', () => {
  it("pre-fills a new rule with the template's suggestion", () => {
    expect(formValueFrom(maxDays, null, DAY)).toMatchObject({ template: 'MAX_DAYS_IN_ROW', count: '6', strength: 'SOFT', weight: '' });
  });

  it('leaves everything empty where the template has no suggestion (never guessed)', () => {
    expect(formValueFrom(freeAfterNights, null, DAY)).toMatchObject({ count: '', strength: '', weight: '' });
  });

  it('fills an existing rule as stored; "Gültig ab" not before its start', () => {
    const r = templateRule({ count: 5, strength: 'HARD', weight: null, employeeId: 'e1', validFrom: '2027-01-01' });
    expect(formValueFrom(maxDays, r, DAY)).toMatchObject({ count: '5', strength: 'HARD', employee: 'e1', validFrom: '2027-01-01' });
  });
});

describe('validateForm', () => {
  it('accepts the suggestion once a weight is chosen', () => {
    expect(validateForm(value(), maxDays, null)).toEqual({ weight: 'Eine weiche Regel braucht ein Gewicht (1 bis 5)' });
    expect(validateForm(value({ weight: '2' }), maxDays, null)).toEqual({});
  });

  it('wants a template, and hard or soft when there is no suggestion', () => {
    expect(validateForm(value(), undefined, null)).toEqual({ template: 'Bitte eine Vorlage wählen' });
    expect(validateForm(formValueFrom(freeAfterNights, null, DAY), freeAfterNights, null)).toEqual({
      count: 'Zahl fehlt (Tage)',
      strength: 'Hart oder weich wählen',
    });
  });

  it("checks the number against the template's minimum", () => {
    expect(validateForm(value({ count: '0', weight: '1' }), maxDays, null).count).toBe('Zahl: mindestens 1');
    expect(validateForm(value({ count: '32', weight: '1' }), maxDays, null).count).toBe('Zahl: höchstens 31');
    expect(validateForm(value({ count: '2,5', weight: '1' }), maxDays, null).count).toBe('Ganze Zahl');
  });

  it('wants weekdays or both shifts, depending on the template', () => {
    const base = { strength: 'HARD' as const };
    expect(validateForm(value({ ...base, template: 'NEVER_ON_WEEKDAYS' }), neverOn, null)).toEqual({ weekdays: 'Mindestens einen Wochentag wählen' });
    expect(validateForm(value({ ...base, template: 'NOT_NEXT_DAY' }), notNext, null)).toEqual({
      after: 'Erster Dienst fehlt',
      next: 'Dienst am nächsten Tag fehlt',
    });
  });

  it('does not allow a change before the rule started', () => {
    const r = templateRule({ validFrom: '2026-12-01' });
    expect(validateForm(value({ weight: '1', validFrom: '2026-11-01' }), maxDays, r).validFrom).toBe('Nicht vor dem 01.12.2026');
  });
});

describe('toRequest', () => {
  it("sends only the template's own field", () => {
    expect(toRequest(value({ count: '5', weekdays: ['MONDAY'], after: 'NACHT', weight: '2', employee: 'e1' }), maxDays)).toEqual({
      template: 'MAX_DAYS_IN_ROW',
      employeeId: 'e1',
      count: 5,
      weekdays: null,
      after: null,
      next: null,
      strength: 'SOFT',
      weight: 2,
      validFrom: DAY,
    });
    expect(toRequest(value({ template: 'NEVER_ON_WEEKDAYS', weekdays: ['WEDNESDAY'], strength: 'HARD', weight: '2' }), neverOn)).toMatchObject({
      count: null,
      weekdays: ['WEDNESDAY'],
      weight: null,
      employeeId: null,
    });
    expect(toRequest(value({ template: 'NOT_NEXT_DAY', after: 'NACHT', next: 'FRUEH', strength: 'HARD' }), notNext)).toMatchObject({
      after: 'NACHT',
      next: 'FRUEH',
      count: null,
    });
  });
});

describe('mapServerErrors', () => {
  it('puts backend errors next to their fields', () => {
    expect(
      mapServerErrors([
        { field: 'count', message: 'Zahl: mindestens 1' },
        { field: 'weekdays[0]', message: 'Ungültiger Tag' },
        { field: 'employeeId', message: 'Mitarbeiter nicht gefunden' },
      ]),
    ).toEqual({ count: 'Zahl: mindestens 1', weekdays: 'Ungültiger Tag', employee: 'Mitarbeiter nicht gefunden' });
  });
});

describe('ruleDetails', () => {
  it('describes the rule in words', () => {
    expect(ruleDetails(templateRule({ count: 6 }), maxDays)).toBe('6 Tage');
    expect(ruleDetails(templateRule({ template: 'NEVER_ON_WEEKDAYS', count: null, weekdays: ['FRIDAY', 'WEDNESDAY'] }), neverOn)).toBe('Mi, Fr');
    expect(ruleDetails(templateRule({ template: 'NOT_NEXT_DAY', count: null, after: 'NACHT', next: 'FRUEH' }), notNext)).toBe(
      'nach Nacht kein Früh am nächsten Tag',
    );
  });
});
