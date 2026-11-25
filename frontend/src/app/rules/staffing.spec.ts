import { TEST_BUILDINGS, station } from '../testing/test-employees';
import { StaffingCells, StaffingLine, rowKey, sameGrid, stationTables, toGrid, toLines, validateGrid } from './staffing';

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
