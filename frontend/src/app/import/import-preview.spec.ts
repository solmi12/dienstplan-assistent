import { HttpErrorResponse } from '@angular/common/http';
import { importedPerson, question } from '../testing/test-import';
import {
  contractLabel,
  dayHeaders,
  groupQuestions,
  hours,
  monthLabel,
  uploadErrorMessage,
} from './import-preview';

describe('import preview helpers', () => {
  it('names the month in German', () => {
    expect(monthLabel('2026-12')).toBe('Dezember 2026');
    expect(monthLabel('2027-01')).toBe('Januar 2027');
  });

  it('writes hours and contracts like MediFox', () => {
    expect(hours(38.5)).toBe('38,50');
    expect(hours(-2.5)).toBe('-2,50');
    expect(hours(null)).toBe('');
    expect(contractLabel({ hours: '104.00', period: 'JAHR' })).toBe('104,00 Std./Jahr');
    expect(contractLabel({ hours: '27.00', period: 'WOCHE' })).toBe('27,00 Std./Woche');
  });

  it('groups questions in a fixed order and keeps unknown types', () => {
    const groups = groupQuestions([
      question({ id: 'code:F9', type: 'UNKNOWN_CODE' }),
      question({ id: 'person:6', type: 'NEW_PERSON' }),
      question({ id: 'month', type: 'MONTH_MISSING' }),
      question({ id: 'x', type: 'SOMETHING_NEW' as never }),
      question({ id: 'entry:6:2026-12-01:e1', type: 'ENTRY_CONFLICT' }),
    ]);
    expect(groups.map((g) => g.title)).toEqual([
      'Monat',
      'Personen',
      'Einträge in der App',
      'Schichtcodes und Stationen',
      'Weitere Fragen',
    ]);
    expect(groups[1].questions.map((q) => q.id)).toEqual(['person:6']);
  });

  it('builds the day columns from the dates in the file, with weekends and holidays', () => {
    const people = [
      importedPerson({ days: [{ date: '2026-12-26', code: null, marks: [], cell: 'AB6' }] }),
      importedPerson({
        row: 9,
        days: [{ date: '2026-12-25', code: 'F6', marks: [], cell: 'AA9' }],
      }),
    ];
    const heads = dayHeaders(people, ['2026-12-25']);
    expect(heads.map((h) => [h.day, h.weekday, h.weekend, h.holiday])).toEqual([
      [25, 'Fr', false, true],
      [26, 'Sa', true, false],
    ]);
  });

  it('turns upload errors into German text', () => {
    const err = (status: number, body: object | null = null) =>
      new HttpErrorResponse({ status, error: body });
    expect(uploadErrorMessage(err(400, { detail: 'Die Datei ist leer' }))).toBe(
      'Die Datei ist leer',
    );
    expect(uploadErrorMessage(err(413))).toBe('Die Datei ist zu groß (höchstens 10 MB).');
    expect(uploadErrorMessage(err(403))).toContain('nur die PDL');
    expect(uploadErrorMessage(err(0))).toBe('Keine Verbindung zum Server.');
    expect(uploadErrorMessage(new Error('x'))).toContain('nicht geklappt');
  });
});
