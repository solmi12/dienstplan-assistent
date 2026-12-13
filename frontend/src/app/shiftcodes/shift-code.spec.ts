import { shiftCode } from '../testing/test-shift-codes';
import {
  codeSegments,
  daySegments,
  formatHours,
  formatTime,
  groupByCategory,
  missingSetupLabel,
  qualificationLabel,
  todayIso,
} from './shift-code';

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

  it('shows hours exactly as written in the legend, with a German comma', () => {
    expect(formatHours('7.00')).toBe('7,00 h');
    expect(formatHours('6.67')).toBe('6,67 h'); // not rounded, not recalculated
    expect(formatHours('10.00')).toBe('10,00 h');
  });

  it('shows nothing when the legend has no hours', () => {
    expect(formatHours(null)).toBe('');
    expect(formatHours('')).toBe('');
  });

  it('names what the PDL still has to set', () => {
    expect(missingSetupLabel(['ALLOWED_QUALIFICATIONS', 'BUILDING'])).toBe('Qualifikationen, Station');
    expect(missingSetupLabel([])).toBe('');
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

  it('has no bar when start = end (the legend writes 12:00–12:00 for "no time range")', () => {
    expect(daySegments('12:00:00', '12:00:00')).toEqual([]);
    expect(daySegments('08:00:00', '08:00:00')).toEqual([]);
  });

  it('shows both ranges of a split shift', () => {
    const gd = { start: '06:00:00', end: '12:00:00', start2: '18:00:00', end2: '21:00:00' };
    expect(codeSegments(gd)).toEqual([
      { left: 25, width: 25 },
      { left: 75, width: 12.5 },
    ]);
  });
});
