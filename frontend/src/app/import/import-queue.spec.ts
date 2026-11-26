import { preview } from '../testing/test-import';
import {
  QueueItem,
  afterFirstRead,
  duplicateMonths,
  importable,
  monthParam,
  newItem,
  sortByMonth,
  startBlocker,
} from './import-queue';

const file = (name: string) => new File(['x'], name);
const item = (key: number, o: Partial<QueueItem> = {}): QueueItem => ({
  ...newItem(key, file(`f${key}.xlsx`)),
  reading: false,
  ...o,
});

describe('import queue', () => {
  it('learns month and problems from the first read', () => {
    expect(afterFirstRead(newItem(1, file('a.xlsx')), preview({ month: '2026-11' }))).toMatchObject(
      {
        reading: false,
        fileMonth: '2026-11',
        problem: '',
      },
    );
    const bad = afterFirstRead(
      newItem(2, file('b.xlsx')),
      preview({
        canImport: false,
        problems: [{ level: 'ERROR', cell: null, message: 'Aufbau der Datei nicht erkannt' }],
      }),
    );
    expect(bad.problem).toBe('Aufbau der Datei nicht erkannt');
  });

  it('sorts oldest month first, files without a month last', () => {
    const sorted = sortByMonth([
      item(1, { fileMonth: '2026-12' }),
      item(2),
      item(3, { fileMonth: '2026-10' }),
      item(4, { chosenMonth: '2026-11' }),
      item(5, { fileMonth: '2026-09', problem: 'kaputt' }),
    ]);
    expect(sorted.map((i) => i.key)).toEqual([3, 4, 1, 2, 5]);
  });

  it('sends the month only for files that name none', () => {
    expect(monthParam(item(1, { fileMonth: '2026-12' }))).toBeUndefined();
    expect(monthParam(item(2, { chosenMonth: '2026-11' }))).toBe('2026-11');
  });

  it('says what blocks the start and which files will run', () => {
    expect(startBlocker([item(1, { reading: true })])).toContain('noch gelesen');
    expect(startBlocker([item(1, { fileMonth: '2026-12' }), item(2), item(3)])).toBe(
      'Bei 2 Dateien fehlt der Monat.',
    );
    expect(startBlocker([item(1, { problem: 'kaputt' })])).toContain('Keine Datei');
    const ok = [item(1, { fileMonth: '2026-12' }), item(2, { problem: 'kaputt' })];
    expect(startBlocker(ok)).toBe('');
    expect(importable(ok).map((i) => i.key)).toEqual([1]);
  });

  it('warns about the same month twice', () => {
    expect([
      ...duplicateMonths([
        item(1, { fileMonth: '2026-12' }),
        item(2, { chosenMonth: '2026-12' }),
        item(3, { fileMonth: '2026-11' }),
      ]),
    ]).toEqual(['2026-12']);
  });
});
