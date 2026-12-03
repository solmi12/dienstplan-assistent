import { TEST_BUILDINGS, station } from '../testing/test-employees';
import { HttpErrorResponse } from '@angular/common/http';
import {
  StaffingCells,
  StaffingLine,
  applySuggestion,
  firstOfNextMonth,
  shortMonth,
  suggestionText,
  periodText,
  rowKey,
  sameGrid,
  stationTables,
  toGrid,
  toLines,
  validFromError,
  validateGrid,
} from './staffing';

const cells = (o: Partial<StaffingCells> = {}): StaffingCells => ({
  minFachkraft: '1',
  minHelfer: '2',
  idealFachkraft: '',
  idealHelfer: '',
  ...o,
});
const tables = stationTables(TEST_BUILDINGS);

describe('stationTables', () => {
  it('shows every station, then all stations together', () => {
    expect(tables.map((t) => t.name)).toEqual(['Altbau (AB)', 'Neubau (NB)', 'Alle Stationen zusammen']);
    // fewer than 2 stations: the whole-home table is "Ganzes Haus"
    expect(stationTables([]).map((t) => [t.id, t.name])).toEqual([[null, 'Ganzes Haus']]);
    expect(stationTables(TEST_BUILDINGS.slice(0, 1)).map((t) => t.name)).toEqual(['Altbau (AB)', 'Ganzes Haus']);
    expect(tables[2].id).toBeNull();
  });

  it('shows an inactive station only while it still has numbers (so saving never drops them)', () => {
    const old = station({ id: 'b9', code: 'ALT', name: 'Alte Station', active: false });
    expect(stationTables([...TEST_BUILDINGS, old]).map((t) => t.id)).toEqual(['b1', 'b2', null]);
    expect(stationTables([...TEST_BUILDINGS, old], [{ buildingId: 'b9' }]).map((t) => t.name)).toContain(
      'Alte Station (ALT) – inaktiv',
    );
  });
});

describe('toGrid / toLines', () => {
  it('round-trips the saved lines; rows without a line stay empty', () => {
    const lines: StaffingLine[] = [
      { buildingId: 'b1', category: 'FRUEH', minFachkraft: 1, minHelfer: 2, idealFachkraft: 2, idealHelfer: null },
      { buildingId: null, category: 'NACHT', minFachkraft: 1, minHelfer: 0, idealFachkraft: null, idealHelfer: null },
    ];
    const grid = toGrid(lines.map((l) => ({ ...l, id: 'x' })));
    expect(grid[rowKey('b1', 'FRUEH')]).toEqual({ minFachkraft: '1', minHelfer: '2', idealFachkraft: '2', idealHelfer: '' });
    expect(grid[rowKey('b1', 'SPAET')]).toBeUndefined();
    expect(toLines(grid, tables)).toEqual(lines);
  });

  it('leaves out empty rows (= not set) and sends 0 as 0', () => {
    const grid = {
      [rowKey('b2', 'SPAET')]: cells({ minFachkraft: '0', minHelfer: ' 3 ' }),
      [rowKey('b2', 'NACHT')]: cells({ minFachkraft: '', minHelfer: '' }),
    };
    expect(toLines(grid, tables)).toEqual([
      { buildingId: 'b2', category: 'SPAET', minFachkraft: 0, minHelfer: 3, idealFachkraft: null, idealHelfer: null },
    ]);
  });
});

describe('validateGrid', () => {
  it('accepts filled and empty rows', () => {
    expect(validateGrid({ a: cells(), b: cells({ minFachkraft: '', minHelfer: '' }) })).toEqual({});
  });

  it('wants both minimums once a row is used (0 is allowed)', () => {
    expect(validateGrid({ a: cells({ minHelfer: '', idealFachkraft: '2' }) })).toEqual({
      a: { minHelfer: 'Minimum fehlt (0 ist erlaubt)' },
    });
  });

  it('accepts only whole numbers from 0', () => {
    expect(validateGrid({ a: cells({ minFachkraft: '1,5', minHelfer: '-1' }) })).toEqual({
      a: { minFachkraft: 'Ganze Zahl ab 0', minHelfer: 'Ganze Zahl ab 0' },
    });
  });

  it('does not allow "besser" below the minimum', () => {
    expect(validateGrid({ a: cells({ idealFachkraft: '0', idealHelfer: '2' }) })).toEqual({
      a: { idealFachkraft: 'Nicht unter dem Minimum' },
    });
  });
});

describe('sameGrid', () => {
  it('ignores whitespace and rows that are empty on one side only', () => {
    expect(sameGrid({ a: cells() }, { a: cells({ minHelfer: ' 2' }) })).toBe(true);
    expect(sameGrid({}, { a: cells({ minFachkraft: '', minHelfer: '' }) })).toBe(true);
    expect(sameGrid({ a: cells() }, {})).toBe(false);
  });
});

describe('valid from (lists per period)', () => {
  it('describes the period of a list', () => {
    expect(periodText({ validFrom: '2026-12-01', validTo: null })).toBe('Gültig ab 01.12.2026');
    expect(periodText({ validFrom: '2026-12-01', validTo: '2027-01-31' })).toBe('Gültig ab 01.12.2026 bis 31.01.2027');
    expect(periodText({ validFrom: null, validTo: null })).toBe('');
  });

  it('suggests the 1st of next month, also over the year end', () => {
    expect(firstOfNextMonth('2026-11-27')).toBe('2026-12-01');
    expect(firstOfNextMonth('2026-12-01')).toBe('2027-01-01');
    expect(firstOfNextMonth('2027-01-31')).toBe('2027-02-01');
  });

  it('takes the message for "Gültig ab" from a 400 field or a 409', () => {
    const http = (status: number, error: object) => new HttpErrorResponse({ status, error });
    expect(validFromError(http(400, { detail: 'x', errors: [{ field: 'validFrom', message: 'Gültig ab fehlt' }] }))).toBe(
      'Gültig ab fehlt',
    );
    expect(validFromError(http(409, { detail: 'Es gibt schon eine Besetzung ab 01.01.2027.' }))).toBe(
      'Es gibt schon eine Besetzung ab 01.01.2027.',
    );
    expect(validFromError(http(400, { detail: 'x', errors: [{ field: 'requirements[0].minHelfer', message: 'y' }] }))).toBe('');
    expect(validFromError(http(500, {}))).toBe('');
  });
});

describe('suggestion from the imports', () => {
  it('names months short and German', () => {
    expect(shortMonth('2026-12')).toBe('Dez 2026');
    expect(shortMonth('2027-03')).toBe('Mär 2027');
  });

  it('says from how many months the numbers come', () => {
    expect(suggestionText(['2026-12', '2027-01'])).toBe(
      'Aus 2 importierten Monaten (Dez 2026, Jan 2027): niedrigste Besetzung = Minimum, höchste = besser. Bitte prüfen.',
    );
    expect(suggestionText(['2026-12'])).toContain('Aus 1 importierten Monat (Dez 2026)');
    expect(suggestionText([])).toBe('Noch keine importierten Monate.');
  });

  it('puts the suggested rows into the grid and keeps all other rows as typed', () => {
    const grid = { [rowKey('b1', 'FRUEH')]: cells({ minFachkraft: '3' }), [rowKey(null, 'FRUEH')]: cells() };
    const out = applySuggestion(grid, [
      { buildingId: null, category: 'FRUEH', minFachkraft: 1, minHelfer: 0, idealFachkraft: 2, idealHelfer: null },
    ]);
    expect(out[rowKey('b1', 'FRUEH')].minFachkraft).toBe('3');
    expect(out[rowKey(null, 'FRUEH')]).toEqual({ minFachkraft: '1', minHelfer: '0', idealFachkraft: '2', idealHelfer: '' });
  });
});
