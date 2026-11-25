import { contractDates, contractHours, formatDate, groupLabel, matchesSearch, missingSetupLabels } from './employee';

describe('employee helpers', () => {
  it('shows contract hours exactly as stored, German style, per week or year', () => {
    expect(contractHours({ hours: '40.00', period: 'WOCHE' })).toBe('40,00 Std./Woche');
    expect(contractHours({ hours: '104.00', period: 'JAHR' })).toBe('104,00 Std./Jahr');
    expect(contractHours({ hours: '27', period: 'WOCHE' })).toBe('27 Std./Woche'); // no added decimals
  });

  it('labels groups and leaves a missing group empty (never guessed)', () => {
    expect(groupLabel('FACHKRAFT')).toBe('Fachkraft');
    expect(groupLabel('SONSTIGE')).toBe('Sonstige');
    expect(groupLabel(null)).toBe('');
  });

  it('names what the PDL still has to set', () => {
    expect(missingSetupLabels(['GROUP', 'CONTRACT'])).toEqual(['Gruppe fehlt', 'Vertrag fehlt']);
    expect(missingSetupLabels([])).toEqual([]);
  });

  it('formats dates the German way', () => {
    expect(formatDate('2026-12-01')).toBe('01.12.2026');
  });

  it('mentions contract dates only when they matter today', () => {
    const today = '2026-11-25';
    expect(contractDates({ validFrom: '2020-01-01', validTo: null }, today)).toBe('');
    expect(contractDates({ validFrom: '2026-12-01', validTo: null }, today)).toBe('ab 01.12.2026');
    expect(contractDates({ validFrom: '2020-01-01', validTo: '2026-12-31' }, today)).toBe('bis 31.12.2026');
  });

  it('finds people by name or title, ignoring case', () => {
    const anna = { name: 'Muster, Anna', title: 'Pflegefachkraft' };
    expect(matchesSearch(anna, '')).toBe(true);
    expect(matchesSearch(anna, 'anna')).toBe(true);
    expect(matchesSearch(anna, 'PFLEGE')).toBe(true);
    expect(matchesSearch(anna, 'Bert')).toBe(false);
    expect(matchesSearch({ name: 'Beispiel, Bert', title: null }, 'bert')).toBe(true);
  });
});
