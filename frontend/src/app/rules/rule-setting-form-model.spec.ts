import { azubiSwitch, groupRule, ruleSetting, weekendsRule } from '../testing/test-rule-settings';
import {
  RuleSettingFormValue,
  formValueFrom,
  toRequest,
  validateForm,
  versionHint,
} from './rule-setting-form-model';
import { learningText, weekendsText } from './rule-setting';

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
      onlyPercent: '',
      likesPercent: '',
      minShifts: '',
      minFreeWeekends: '',
      minWorkedWeekends: '',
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
    expect(validateForm(value({ validFrom: '2026-11-01' }), changed).validFrom).toContain(
      'Nicht vor dem 01.12.2026',
    );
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
    expect(toRequest(value({ strength: 'SOFT', weight: '3' }), ruleSetting({}))).toMatchObject({
      strength: 'SOFT',
      weight: 3,
    });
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
    expect(versionHint({ validFrom: DAY }, ruleSetting({}))).toBe(
      'Gilt ab 01.12.2026. Bis dahin gilt die bisherige Einstellung.',
    );
    expect(versionHint({ validFrom: DAY }, ruleSetting({ validFrom: DAY, isDefault: false }))).toBe(
      'Ändert die Einstellung ab diesem Tag direkt.',
    );
  });
});

describe('learning "kann nur" / "lieber" (PREFERENCE_LEARNING)', () => {
  const learning = ruleSetting({
    type: 'PREFERENCE_LEARNING',
    label: 'Kann nur / lieber aus den Plänen lernen',
    kind: 'LEARNING',
    strength: null,
    hours: null,
    lawHours: null,
    onlyPercent: 80,
    likesPercent: 70,
    minShifts: null,
  });
  const v = (o: Partial<RuleSettingFormValue> = {}) => ({ ...formValueFrom(learning, DAY), ...o });

  it('fills the percents and leaves "minimum" empty when not set', () => {
    expect(v()).toMatchObject({ onlyPercent: '80', likesPercent: '70', minShifts: '' });
    expect(learningText(learning)).toBe(
      'Kann nur ab 80 % · lieber ab 70 % · Mindestzahl Dienste nicht festgelegt',
    );
    expect(learningText({ ...learning, minShifts: 20 })).toContain('mind. 20 Dienste');
  });

  it('checks percents 1–100, "lieber" below "kann nur", minimum ≥ 1 or empty', () => {
    expect(validateForm(v(), learning)).toEqual({});
    expect(validateForm(v({ onlyPercent: '101', likesPercent: '0' }), learning)).toEqual({
      onlyPercent: 'Prozent: 1 bis 100',
      likesPercent: 'Prozent: 1 bis 100',
    });
    expect(validateForm(v({ likesPercent: '90' }), learning).likesPercent).toBe(
      '„Lieber“ muss unter „Kann nur“ liegen',
    );
    expect(validateForm(v({ minShifts: '0' }), learning).minShifts).toContain('ab 1');
    expect(validateForm(v({ minShifts: '20' }), learning)).toEqual({});
  });

  it('sends percents and minimum only for the learning entry', () => {
    expect(toRequest(v({ minShifts: '' }), learning)).toEqual({
      active: true,
      strength: null,
      weight: null,
      hours: null,
      onlyPercent: 80,
      likesPercent: 70,
      minShifts: null,
      validFrom: DAY,
    });
    expect(toRequest(v({ minShifts: '20' }), learning).minShifts).toBe(20);
    expect(toRequest(value(), ruleSetting({}))).not.toHaveProperty('onlyPercent');
  });
});

describe('weights for suggestions (kind WEIGHT)', () => {
  const weight = ruleSetting({
    type: 'TEST_WEIGHT',
    label: 'Testgewicht A',
    kind: 'WEIGHT',
    strength: 'SOFT',
    weight: 2,
    hours: null,
    lawHours: null,
  });

  it('needs a weight and sends it', () => {
    const v = formValueFrom(weight, DAY);
    expect(validateForm(v, weight)).toEqual({});
    expect(validateForm({ ...v, weight: '' }, weight).weight).toBe('Gewicht fehlt (1 bis 5)');
    expect(toRequest({ ...v, weight: '5' }, weight)).toEqual({
      active: true,
      strength: null,
      weight: 5,
      hours: null,
      validFrom: DAY,
    });
  });
});

describe('weekends: free and worked per month (WEEKENDS)', () => {
  const weekends = weekendsRule();
  const v = (o: Partial<RuleSettingFormValue> = {}) => ({ ...formValueFrom(weekends, DAY), ...o });

  it('fills both numbers and describes them', () => {
    expect(v()).toMatchObject({ minFreeWeekends: '1', minWorkedWeekends: '1' });
    expect(weekendsText(weekends)).toBe('mind. 1 frei · mind. 1 gearbeitet');
  });

  it('needs whole numbers from 0, each error at its own field', () => {
    expect(validateForm(v(), weekends)).toEqual({});
    expect(validateForm(v({ minFreeWeekends: '0', minWorkedWeekends: '0' }), weekends)).toEqual({});
    expect(validateForm(v({ minFreeWeekends: '', minWorkedWeekends: '-1' }), weekends)).toEqual({
      minFreeWeekends: 'Zahl fehlt',
      minWorkedWeekends: 'Ganze Zahl ab 0',
    });
    expect(validateForm(v({ minFreeWeekends: '1,5' }), weekends).minFreeWeekends).toBe('Ganze Zahl ab 0');
  });

  it('allows free + worked up to 4 together (every month has at least 4 weekends), shown at both inputs', () => {
    expect(validateForm(v({ minFreeWeekends: '2', minWorkedWeekends: '2' }), weekends)).toEqual({});
    expect(validateForm(v({ minFreeWeekends: '4', minWorkedWeekends: '0' }), weekends)).toEqual({});
    const sum = 'Frei + gearbeitet zusammen höchstens 4 (jeder Monat hat mindestens 4 Wochenenden)';
    expect(validateForm(v({ minFreeWeekends: '3', minWorkedWeekends: '2' }), weekends)).toEqual({
      minFreeWeekends: sum,
      minWorkedWeekends: sum,
    });
    // a missing or wrong number is reported first, no sum message then
    expect(validateForm(v({ minFreeWeekends: '9', minWorkedWeekends: '' }), weekends)).toEqual({
      minWorkedWeekends: 'Zahl fehlt',
    });
  });

  it('sends both numbers next to on/off, strength and weight; other rules never get them', () => {
    expect(toRequest(v({ strength: 'SOFT', weight: '3', minFreeWeekends: ' 2 ', minWorkedWeekends: '0' }), weekends)).toEqual({
      active: true,
      strength: 'SOFT',
      weight: 3,
      hours: null,
      minFreeWeekends: 2,
      minWorkedWeekends: 0,
      validFrom: DAY,
    });
    expect(toRequest(value(), ruleSetting({}))).not.toHaveProperty('minFreeWeekends');
    expect(validateForm(value(), ruleSetting({}))).toEqual({});
  });
});
