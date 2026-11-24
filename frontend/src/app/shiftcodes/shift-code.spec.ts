import { shiftCode } from '../testing/test-shift-codes';
import { daySegments, formatHours, formatTime, groupByCategory, qualificationLabel, todayIso } from './shift-code';

describe('groupByCategory', () => {
  it('groups in legend order, keeps the order inside a group and drops empty categories', () => {
    const groups = groupByCategory([
      shiftCode({ code: 'N', category: 'NACHT' }),
      shiftCode({ code: 'F6', category: 'FRUEH' }),
      shiftCode({ code: 'F8', category: 'FRUEH' }),
    ]);
    expect(groups.map((g) => g.label)).toEqual(['Frühdienst', 'Nachtdienst']);
    expect(groups[0].codes.map((c) => c.code)).toEqual(['F6', 'F8']);
  });
});

describe('formatting', () => {
  it('shortens times to hours and minutes', () => {
    expect(formatTime('06:15:00')).toBe('06:15');
    expect(formatTime(null)).toBe('');
  });

  it('shows hours from the legend with two decimals, German style', () => {
    expect(formatHours(7)).toBe('7,00 h');
    expect(formatHours(7.5)).toBe('7,50 h');
    expect(formatHours(0)).toBe('0,00 h');
  });

  it('shows "Soll" when the legend has no hours (Urlaub = daily target)', () => {
    expect(formatHours(null)).toBe('Soll');
    expect(formatHours(undefined)).toBe('Soll');
  });

  it('translates qualifications and keeps unknown ones', () => {
    expect(qualificationLabel('FACHKRAFT')).toBe('Fachkraft');
    expect(qualificationLabel('NEU')).toBe('NEU');
  });

  it('gives today in local time', () => {
    expect(todayIso(new Date(2026, 0, 5, 23, 30))).toBe('2026-01-05');
  });
});

describe('daySegments', () => {
  it('places a day shift on the 24-hour bar', () => {
    expect(daySegments('06:00:00', '12:00:00')).toEqual([{ left: 25, width: 25 }]);
  });

  it('splits a night shift at midnight', () => {
    expect(daySegments('18:00:00', '06:00:00')).toEqual([
      { left: 75, width: 25 },
      { left: 0, width: 25 },
    ]);
  });

  it('has no bar for codes without times', () => {
    expect(daySegments(null, null)).toEqual([]);
  });
});
