import { entry, schedule, schedulePerson } from '../testing/test-schedule';
import { cellOf, entriesAt, isCareShift, scheduleRows, stationsOf, timesOf } from './schedule';

describe('schedule for the month grid', () => {
  it('makes only care shifts clickable', () => {
    expect(isCareShift({ category: 'GETEILT' })).toBe(true);
    expect(isCareShift({ category: 'ABWESEND' })).toBe(false);
    expect(cellOf([entry({})], true)).toEqual({ code: 'F6', marks: ['AB'], selectable: true });
    expect(
      cellOf([entry({ category: 'VERWALTUNG', code: 'A1', stationCode: null })], true).selectable,
    ).toBe(false);
    expect(cellOf([entry({})], false).selectable).toBe(false);
  });

  it('shows a main code with small marks, and keeps several entries', () => {
    const cell = cellOf(
      [entry({}), entry({ code: 'FW', category: 'MARKER', stationCode: null, fromMark: true })],
      true,
    );
    expect(cell).toEqual({ code: 'F6', marks: ['AB', 'FW'], selectable: true });
    expect(cellOf([entry({}), entry({ code: 'S', category: 'SPAET' })], true).code).toBe('F6 S');
  });

  it('turns people into rows: group missing as badge, balance as columns, station filter', () => {
    const rows = scheduleRows(schedule(), true);
    expect(rows.map((r) => r.name)).toEqual(['Muster, Anna', 'Beispiel, Ben']);
    expect(rows[0].sub).toBe('Fachkraft · AB');
    expect(rows[0].extra).toEqual(['154,00', '-2,50', '150,00', '-6,50']);
    expect(rows[0].cells.get('2026-12-02')).toMatchObject({ code: 'UR', selectable: false });
    expect(rows[1].badge).toEqual({ label: 'Gruppe fehlt', setup: true });
    expect(rows[1].extra).toEqual(['', '', '', '']);
    expect(scheduleRows(schedule(), true, 'NB').map((r) => r.id)).toEqual(['e2']);
    expect(stationsOf(schedule())).toEqual(['AB', 'NB']);
    expect(rows[0].station).toBe('AB');
    const withColumn = scheduleRows(schedule(), false, null, true);
    expect(withColumn[0].sub).toBe('Fachkraft'); // the station has its own column
    expect(withColumn[0].station).toBe('AB');
  });

  it('finds what was clicked and writes times', () => {
    const { person, entries } = entriesAt(schedule(), 'e2', '2026-12-01');
    expect(person?.name).toBe('Beispiel, Ben');
    expect(entries.map((e) => e.code)).toEqual(['N']);
    expect(timesOf(entry({}))).toBe('06:15–13:45');
    expect(timesOf(entry({ start: '06:00', end: '10:00', start2: '16:00', end2: '20:00' }))).toBe(
      '06:00–10:00 und 16:00–20:00',
    );
    expect(entriesAt(schedulePerson({}) && schedule(), 'x', '2026-12-01').person).toBeNull();
  });

  it('marks a cell locked when a main entry is fixed', () => {
    expect(cellOf([entry({ code: 'UR', locked: true, stationCode: null })], false).locked).toBe(true);
    expect(cellOf([entry({})], false).locked).toBeUndefined();
  });
});
