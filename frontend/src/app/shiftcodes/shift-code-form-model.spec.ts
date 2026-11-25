import { shiftCode } from '../testing/test-shift-codes';
import {
  ShiftCodeFormValue,
  formValueFrom,
  toRequest,
  validateForm,
  versionHint,
} from './shift-code-form-model';

const TODAY = '2026-11-25';
const valid = (o: Partial<ShiftCodeFormValue> = {}): ShiftCodeFormValue => ({
  ...formValueFrom(null, TODAY),
  code: 'F6',
  label: 'Frühdienst',
  start: '06:15',
  end: '13:45',
  ...o,
});

describe('formValueFrom', () => {
  it('fills the form exactly as stored, also "no time" entries like 12:00–12:00', () => {
    const x = shiftCode({
      code: 'X',
      start: '12:00:00',
      end: '12:00:00',
      hours: null,
      breakMinutes: null,
      allBuildings: false,
    });
    const v = formValueFrom(x, TODAY);
    expect([v.start, v.end, v.hours, v.breakMinutes, v.building]).toEqual([
      '12:00',
      '12:00',
      '',
      '',
      'UNSET',
    ]);
  });

  it('opens a split shift with its second range', () => {
    const v = formValueFrom(shiftCode({ start2: '15:00:00', end2: '20:45:00' }), TODAY);
    expect([v.split, v.start2, v.end2]).toEqual([true, '15:00', '20:45']);
  });

  it('keeps "Ganzer Tag" as stored, e.g. FW = no although it is an absence', () => {
    expect(formValueFrom(shiftCode({ code: 'UR', category: 'ABWESEND', blocksDay: true }), TODAY).blocksDay).toBe(true);
    expect(formValueFrom(shiftCode({ code: 'FW', category: 'ABWESEND', blocksDay: false }), TODAY).blocksDay).toBe(false);
  });

  it('starts a new code empty, valid from today', () => {
    const v = formValueFrom(null, TODAY);
    expect([v.code, v.validFrom, v.building]).toEqual(['', TODAY, 'UNSET']);
  });
});

describe('validateForm', () => {
  it('accepts a complete code', () => {
    expect(validateForm(valid(), null)).toEqual({});
  });

  it('checks code and label like the backend', () => {
    expect(validateForm(valid({ code: '' }), null).code).toBe('Kürzel fehlt');
    expect(validateForm(valid({ code: 'F 6' }), null).code).toBe('Kürzel ohne Leerzeichen');
    expect(validateForm(valid({ code: 'x'.repeat(21) }), null).code).toBe('Höchstens 20 Zeichen');
    expect(validateForm(valid({ label: ' ' }), null).label).toBe('Bezeichnung fehlt');
  });

  it('wants start and end together, and both ranges of a split shift', () => {
    expect(validateForm(valid({ end: '' }), null).end).toBe('Beginn und Ende gehören zusammen');
    expect(validateForm(valid({ split: true, start2: '15:00' }), null).end2).toBe(
      'Zweiter Zeitraum braucht Beginn und Ende',
    );
  });

  it('accepts hours as written (point or comma) and rejects anything else', () => {
    expect(validateForm(valid({ hours: '6.67' }), null).hours).toBeUndefined();
    expect(validateForm(valid({ hours: '6,67' }), null).hours).toBeUndefined();
    expect(validateForm(valid({ hours: '6:40' }), null).hours).toBe(
      'Wie in der Legende, z. B. 7.00',
    );
    expect(validateForm(valid({ breakMinutes: '-5' }), null).breakMinutes).toBe(
      'Ganze Minuten, z. B. 30',
    );
  });

  it('does not allow a date before the current version, nor changing a used version in place', () => {
    const current = shiftCode({ validFrom: '2026-01-01' });
    expect(validateForm(valid({ validFrom: '2025-12-31' }), current).validFrom).toBe(
      'Nicht vor dem 01.01.2026',
    );
    const used = shiftCode({ validFrom: '2026-01-01', usedInPlans: true });
    expect(validateForm(valid({ validFrom: '2026-01-01' }), used).validFrom).toContain(
      'späteres Datum',
    );
    expect(validateForm(valid({ validFrom: '2026-02-01' }), used).validFrom).toBeUndefined();
  });
});

describe('toRequest', () => {
  it('always sends "Ganzer Tag" explicitly', () => {
    expect(toRequest(valid({ blocksDay: true }), null).blocksDay).toBe(true);
    expect(toRequest(valid({ blocksDay: false }), null).blocksDay).toBe(false);
  });

  it('sends hours as written (only a German comma becomes a point) and empty fields as null', () => {
    const r = toRequest(valid({ hours: '6,67', breakMinutes: '' }), null);
    expect(r.hours).toBe('6.67');
    expect(r.breakMinutes).toBeNull();
  });

  it('sends no qualifications as null = "not set yet"', () => {
    expect(toRequest(valid(), null).allowedQualifications).toBeNull();
    expect(toRequest(valid({ fachkraft: true, azubi: true }), null).allowedQualifications).toEqual([
      'FACHKRAFT',
      'AZUBI',
    ]);
  });

  it('drops the second range unless it is a split shift', () => {
    expect(
      toRequest(valid({ split: false, start2: '15:00', end2: '20:00' }), null).start2,
    ).toBeNull();
    expect(toRequest(valid({ split: true, start2: '15:00', end2: '20:00' }), null).end2).toBe(
      '20:00',
    );
  });

  it('handles the house: all, keep the current one, or not set', () => {
    const withHouse = shiftCode({ buildingId: 'b1', allBuildings: false });
    expect(toRequest(valid({ building: 'ALL' }), withHouse)).toMatchObject({
      allBuildings: true,
      buildingId: null,
    });
    expect(toRequest(valid({ building: 'KEEP' }), withHouse)).toMatchObject({
      allBuildings: false,
      buildingId: 'b1',
    });
    expect(toRequest(valid({ building: 'UNSET' }), withHouse)).toMatchObject({
      allBuildings: false,
      buildingId: null,
    });
  });
});

describe('versionHint', () => {
  it('explains whether saving changes this version or starts a new one', () => {
    const current = shiftCode({ validFrom: '2026-01-01' });
    expect(versionHint(valid({ validFrom: '2026-01-01' }), current)).toBe(
      'Ändert diese Version direkt.',
    );
    expect(versionHint(valid({ validFrom: '2026-12-01' }), current)).toContain(
      'Neue Version ab 01.12.2026',
    );
    expect(versionHint(valid(), null)).toBe('');
  });
});
