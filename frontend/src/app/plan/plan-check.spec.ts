import { TEST_BUILDINGS } from '../testing/test-employees';
import { entry, schedule, schedulePerson } from '../testing/test-schedule';
import { violation } from '../testing/test-violations';
import { GridRow, monthDays } from './month-grid-model';
import { checkRequest, countText, markViolations, problemOf, resultText } from './plan-check';

describe('checkRequest', () => {
  it('checks the whole month with every saved entry, station code turned into its id', () => {
    const month = schedule({
      people: [
        schedulePerson({
          entries: [
            entry({}),
            entry({ date: '2026-12-02', shiftCodeId: 'c-ur', code: 'UR', stationCode: null }),
            entry({ date: '2026-12-03', stationCode: 'nb' }),
            entry({ date: '2026-12-04', stationCode: 'XX' }),
          ],
        }),
      ],
    });
    expect(checkRequest(month, TEST_BUILDINGS)).toEqual({
      from: '2026-12-01',
      to: '2026-12-31',
      assignments: [
        { employeeId: 'e1', date: '2026-12-01', shiftCodeId: 'c-f6', buildingId: 'b1' },
        { employeeId: 'e1', date: '2026-12-02', shiftCodeId: 'c-ur', buildingId: null },
        { employeeId: 'e1', date: '2026-12-03', shiftCodeId: 'c-f6', buildingId: 'b2' }, // case does not matter
        { employeeId: 'e1', date: '2026-12-04', shiftCodeId: 'c-f6', buildingId: null }, // unknown station
      ],
    });
    expect(checkRequest(schedule({ month: '2027-02', people: [] }), []).to).toBe('2027-02-28');
  });
});

describe('problemOf', () => {
  it('is hard when any violation is hard, and lists each message (with hint) once', () => {
    expect(problemOf([])).toBeUndefined();
    expect(
      problemOf([
        violation({ strength: 'SOFT', message: 'Testtext A' }),
        violation({
          rule: 'REST_TIME',
          strength: 'HARD',
          message: 'Testtext B',
          hint: 'Testfrage?',
        }),
        violation({ strength: 'SOFT', message: 'Testtext A' }),
      ]),
    ).toEqual({ strength: 'HARD', text: 'Testtext A · Testtext B – Testfrage?' });
    expect(problemOf([violation({ strength: 'SOFT' })])?.strength).toBe('SOFT');
  });

  it('is a question (ASK) for "Gruppe fehlt" or an unconfirmed "kann nur" when nothing is really hard', () => {
    const ask = violation({ rule: 'CAN_ONLY', hint: 'Bitte bestätigen: Kann Anna auch Spät?' });
    expect(problemOf([violation({ strength: 'SOFT' }), ask])?.strength).toBe('ASK');
    expect(problemOf([violation({})])?.strength).toBe('ASK'); // GROUP_MISSING
    expect(problemOf([ask, violation({ rule: 'REST_TIME' })])?.strength).toBe('HARD');
    expect(problemOf([violation({ rule: 'CAN_ONLY', hint: null })])?.strength).toBe('HARD'); // confirmed
  });
});

describe('markViolations', () => {
  const days = monthDays('2026-12', []);
  const row: GridRow = {
    id: 'e1',
    name: 'Muster, Anna',
    cells: new Map([['2026-12-01', { code: 'F6', marks: ['AB'], locked: true }]]),
  };

  it('puts person violations on their cell, also on an empty one; shift violations on the day head', () => {
    const out = markViolations([row], days, [
      violation({ rule: 'REST_TIME', date: '2026-12-01', message: 'Testtext Zelle' }),
      violation({ date: '2026-12-05', strength: 'SOFT', message: 'Testtext leer' }),
      violation({
        date: '2026-12-07',
        employeeId: null,
        buildingId: 'b1',
        message: 'Testtext Tag',
      }),
      violation({ date: '2026-12-01', employeeId: 'e9', message: 'Andere Person' }),
    ]);
    const cells = out.rows[0].cells;
    expect(cells.get('2026-12-01')).toEqual({
      code: 'F6',
      marks: ['AB'],
      locked: true,
      problem: { strength: 'HARD', text: 'Testtext Zelle' },
    });
    expect(cells.get('2026-12-05')).toEqual({
      code: null,
      marks: [],
      problem: { strength: 'SOFT', text: 'Testtext leer' },
    });
    expect(out.days[6].problem).toEqual({ strength: 'HARD', text: 'Testtext Tag' });
    expect(out.days[0].problem).toBeUndefined();
    expect(row.cells.get('2026-12-01')?.problem).toBeUndefined(); // input unchanged
  });
});

describe('countText', () => {
  it('counts hard and soft in German', () => {
    expect(countText(0, 0)).toBe('Keine Verstöße – der Plan hält alle aktiven Regeln ein.');
    expect(countText(1, 0)).toBe('1 Verstoß: 1 hart');
    expect(countText(2, 3)).toBe('5 Verstöße: 2 hart, 3 weich');
    expect(countText(0, 2)).toBe('2 Verstöße: 2 weich');
  });

  describe('markViolations on a day outside "Aktiv ab / bis"', () => {
    it('marks the cell hard and keeps the active range of the row', () => {
      const row: GridRow = {
        id: 'e1',
        name: 'Muster, Anna',
        cells: new Map([['2026-12-20', { code: 'F6', marks: ['AB'] }]]),
        active: { from: '2026-01-01', until: '2026-12-15' },
      };
      const out = markViolations([row], monthDays('2026-12', []), [
        violation({ rule: 'ACTIVE_DATES', date: '2026-12-20', message: 'Testtext außerhalb' }),
      ]);
      expect(out.rows[0].active).toEqual({ from: '2026-01-01', until: '2026-12-15' });
      expect(out.rows[0].cells.get('2026-12-20')?.problem).toEqual({
        strength: 'HARD',
        text: 'Testtext außerhalb',
      });
    });
  });

  describe('countText / resultText', () => {
    it('names the questions to confirm apart from the real errors', () => {
      expect(countText(2, 1)).toBe('3 Verstöße: 2 hart, 1 weich');
      expect(countText(0, 2, 3)).toBe('2 Verstöße: 2 weich · 3 zu bestätigen');
      expect(countText(0, 0, 1)).toBe('Keine Verstöße · 1 zu bestätigen');
      expect(countText(0, 0)).toBe('Keine Verstöße – der Plan hält alle aktiven Regeln ein.');
      expect(
        resultText([
          violation({}),
          violation({ rule: 'REST_TIME' }),
          violation({ rule: 'IDEAL_STAFF', strength: 'SOFT' }),
        ]),
      ).toBe('2 Verstöße: 1 hart, 1 weich · 1 zu bestätigen');
    });
  });
});
