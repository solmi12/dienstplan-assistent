import { defaultValidFrom, hoursText, matchText, monthsText, preselect } from './soll';

describe('Soll formula helpers', () => {
  const confirmed = {
    period: 'WOCHE' as const,
    formula: 'WEEKDAYS',
    label: 'x',
    validFrom: '2026-01-01',
  };
  const sug = { observations: 4, recommended: 'AVERAGE_WEEKS', candidates: [], mismatches: [] };

  it('preselects the confirmed formula, else the recommended one', () => {
    expect(preselect(confirmed, sug)).toBe('WEEKDAYS');
    expect(preselect(null, sug)).toBe('AVERAGE_WEEKS');
    expect(preselect(null, { ...sug, recommended: null })).toBeNull();
  });

  it('offers the oldest imported month first, after a confirmed formula the next month', () => {
    expect(defaultValidFrom(null, ['2026-10', '2026-11'], '2026-12-10')).toBe('2026-10-01');
    expect(defaultValidFrom(null, [], '2026-12-10')).toBe('2027-01-01');
    expect(defaultValidFrom(confirmed, ['2026-10'], '2026-12-10')).toBe('2027-01-01');
    expect(defaultValidFrom({ ...confirmed, validFrom: '2027-04-01' }, [], '2026-12-10')).toBe(
      '2027-04-01',
    );
  });

  it('formats matches, months and hours', () => {
    expect(matchText({ formula: 'F', label: '', matched: 18, total: 20 })).toBe(
      'passt bei 18 von 20',
    );
    expect(matchText({ formula: 'F', label: '', matched: 0, total: 0 })).toBe('');
    expect(monthsText(['2026-10', '2026-12'])).toBe('Oktober 2026 – Dezember 2026');
    expect(monthsText(['2026-12'])).toBe('Dezember 2026');
    expect(hoursText(154)).toBe('154,00');
    expect(hoursText(7.5)).toBe('7,50');
  });
});
