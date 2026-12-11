import { StaffingCountAnswer, counterRows } from './staffing-count';

describe('counterRows', () => {
  const answer: StaffingCountAnswer = {
    lines: [
      {
        buildingId: null,
        stationCode: null,
        shift: 'NACHT',
        minFachkraft: 1,
        minHelfer: 0,
        idealFachkraft: null,
        idealHelfer: null,
      },
      {
        buildingId: 'b1',
        stationCode: 'AB',
        shift: 'FRUEH',
        minFachkraft: 1,
        minHelfer: 2,
        idealFachkraft: 2,
        idealHelfer: null,
      },
      {
        buildingId: 'b2',
        stationCode: 'NB',
        shift: 'FRUEH',
        minFachkraft: 1,
        minHelfer: 1,
        idealFachkraft: null,
        idealHelfer: null,
      },
    ],
    days: [
      {
        date: '2026-12-01',
        counts: [
          { fachkraft: 1, helfer: 0, status: 'OK' },
          { fachkraft: 1, helfer: 2, status: 'BELOW_IDEAL' },
          { fachkraft: 0, helfer: 1, status: 'BELOW_MIN' },
        ],
      },
    ],
  };

  it('labels each line and explains minimum and "better"', () => {
    const rows = counterRows(answer);
    expect(rows.map((r) => r.label)).toEqual(['Nacht alle', 'Früh AB', 'Früh NB']);
    expect(rows[1].title).toBe('mindestens 1 Fachkraft + 2 Helfer, besser 2 + 2');
    expect(rows[1].cells.get('2026-12-01')).toEqual({
      text: '1+2',
      status: 'BELOW_IDEAL',
      title: '1 Fachkraft, 2 Helfer: Minimum erfüllt, „besser“ nicht',
    });
  });

  it('with a station filter keeps that station and the whole-home lines', () => {
    expect(counterRows(answer, 'NB').map((r) => r.label)).toEqual(['Nacht alle', 'Früh NB']);
  });
});
