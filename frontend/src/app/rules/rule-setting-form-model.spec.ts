import { azubiSwitch, groupRule, ruleSetting } from '../testing/test-rule-settings';
import { RuleSettingFormValue, formValueFrom, toRequest, validateForm, versionHint } from './rule-setting-form-model';

const DAY = '2026-12-01';
const value = (o: Partial<RuleSettingFormValue> = {}): RuleSettingFormValue => ({
  ...formValueFrom(ruleSetting({}), DAY),
  ...o,
});

describe('formValueFrom', () => {
  it('fills the form from the setting as it applies, hours German style', () => {
    expect(formValueFrom(ruleSetting({ strength: 'SOFT', weight: 2, hours: 10.5 }), DAY)).toEqual({
      active: true,
      strength: 'SOFT',
      weight: '2',
      hours: '10,5',
      validFrom: DAY,
    });
  });
});

describe('validateForm', () => {
  it('accepts the defaults', () => {
    expect(validateForm(value(), ruleSetting({}))).toEqual({});
  });

  it('wants a weight for a soft rule (none is pre-selected)', () => {
    expect(validateForm(value({ strength: 'SOFT', weight: '' }), ruleSetting({})).weight).toBe(
      'Eine weiche Regel braucht ein Gewicht (1 bis 5)',
    );
    expect(validateForm(value({ strength: 'SOFT', weight: '4' }), ruleSetting({}))).toEqual({});
  });

  it('checks hours like the backend: more than 0, at most 24', () => {
    const s = ruleSetting({});
    expect(validateForm(value({ hours: '' }), s).hours).toBe('Stunden fehlen');
    expect(validateForm(value({ hours: 'elf' }), s).hours).toBe('Zahl, z. B. 11 oder 10,5');
    expect(validateForm(value({ hours: '0' }), s).hours).toBe('Stunden: mehr als 0');
    expect(validateForm(value({ hours: '25' }), s).hours).toBe('Stunden: höchstens 24');
    expect(validateForm(value({ hours: '10,5' }), s).hours).toBeUndefined();
  });

  it('ignores hours for rules without a number', () => {
    expect(validateForm(value({ hours: '' }), groupRule())).toEqual({});
  });

  it('does not allow a date before the current setting started', () => {
    const changed = ruleSetting({ validFrom: '2026-12-01', isDefault: false });
    expect(validateForm(value({ validFrom: '2026-11-01' }), changed).validFrom).toContain('Nicht vor dem 01.12.2026');
    expect(validateForm(value({ validFrom: '' }), changed).validFrom).toBe('Gültig ab fehlt');
  });
});

describe('toRequest', () => {
  it('sends hours as a number and no weight for a hard rule', () => {
    expect(toRequest(value({ hours: '10,5', weight: '3' }), ruleSetting({}))).toEqual({
      active: true,
      strength: 'HARD',
      weight: null,
      hours: 10.5,
      validFrom: DAY,
    });
  });

  it('sends the weight of a soft rule', () => {
    expect(toRequest(value({ strength: 'SOFT', weight: '3' }), ruleSetting({}))).toMatchObject({ strength: 'SOFT', weight: 3 });
  });

  it('sends only on/off and the date for a switch', () => {
    expect(toRequest(value({ active: false, hours: '5' }), azubiSwitch())).toEqual({
      active: false,
      strength: null,
      weight: null,
      hours: null,
      validFrom: DAY,
    });
  });
});

describe('versionHint', () => {
  it('explains from when the change applies', () => {
    expect(versionHint({ validFrom: DAY }, ruleSetting({}))).toBe('Gilt ab 01.12.2026. Bis dahin gilt die bisherige Einstellung.');
    expect(versionHint({ validFrom: DAY }, ruleSetting({ validFrom: DAY, isDefault: false }))).toBe(
      'Ändert die Einstellung ab diesem Tag direkt.',
    );
  });
});
