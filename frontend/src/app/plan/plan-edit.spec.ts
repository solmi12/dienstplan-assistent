import { HttpErrorResponse } from '@angular/common/http';
import { schedule, schedulePerson } from '../testing/test-schedule';
import { shiftCode } from '../testing/test-shift-codes';
import { TEST_BUILDINGS, employee } from '../testing/test-employees';
import {
  editErrors,
  emptyPlan,
  matchesName,
  monthMarks,
  needsStation,
  orderCodes,
  replacePerson,
} from './plan-edit';

describe('orderCodes', () => {
  it('puts UR and WF first, then the legend order; retired codes are left out', () => {
    const codes = [
      shiftCode({ id: 's1', code: 'S1', category: 'SPAET' }),
      shiftCode({ id: 'wf', code: 'WF', category: 'MARKER' }),
      shiftCode({ id: 'f6', code: 'F6', category: 'FRUEH' }),
      shiftCode({ id: 'old', code: 'F9', category: 'FRUEH', active: false }),
      shiftCode({ id: 'ur', code: 'UR', category: 'ABWESEND' }),
      shiftCode({ id: 'f2', code: 'F2', category: 'FRUEH' }),
    ];
    expect(orderCodes(codes).map((c) => c.code)).toEqual(['UR', 'WF', 'F2', 'F6', 'S1']);
  });

  it('offers a station only for care shifts', () => {
    expect(needsStation(shiftCode({ category: 'NACHT' }))).toBe(true);
    expect(needsStation(shiftCode({ category: 'ABWESEND' }))).toBe(false);
    expect(needsStation(null)).toBe(false);
  });
});

describe('editErrors', () => {
  const bad = (errors: object[]) =>
    new HttpErrorResponse({ status: 400, error: { detail: 'x', errors } });

  it('puts "dates[i]" at the day sent there, the rest at the bar', () => {
    expect(
      editErrors(
        bad([
          { field: 'dates[1]', message: 'Testtext Tag' },
          { field: 'shiftCodeId', message: 'Testtext Code' },
        ]),
        ['2027-02-04', '2027-02-05'],
      ),
    ).toEqual({ days: { '2027-02-05': 'Testtext Tag' }, general: ['Testtext Code'] });
  });

  it('shows the detail of a 404', () => {
    const e = new HttpErrorResponse({
      status: 404,
      error: { detail: 'Für April 2027 gibt es keinen Plan' },
    });
    expect(editErrors(e, []).general).toEqual(['Für April 2027 gibt es keinen Plan']);
  });
});

describe('replacePerson', () => {
  it("replaces the person's row, or adds it in name order", () => {
    const s = schedule();
    const anna = schedulePerson({ entries: [] });
    expect(replacePerson(s, anna).people[0].entries).toEqual([]);
    expect(replacePerson(s, anna).people).toHaveLength(2);
    const added = replacePerson(s, schedulePerson({ employeeId: 'e3', name: 'Albers, Test' }));
    // sorted by name like the backend: Albers, Beispiel, Muster
    expect(added.people.map((p) => p.employeeId)).toEqual(['e3', 'e2', 'e1']);
    expect(s.people[0].entries).toHaveLength(2); // input unchanged
  });
});

describe('monthMarks', () => {
  it('marks imported months and months in planning', () => {
    expect(
      monthMarks([
        { month: '2026-12', status: 'PLANNING' },
        { month: '2026-11', status: 'CHOSEN' },
      ]),
    ).toEqual({ '2026-12': 'PLANNING', '2026-11': 'CHOSEN' });
    expect(monthMarks([])).toEqual({});
  });
});

describe('emptyPlan', () => {
  it('lists the employees as given (active in the month) by name, with home station and dates, no entries', () => {
    const plan = emptyPlan(
      '2027-03',
      [
        employee({ id: 'e1', name: 'Muster, Anna', homeBuildingId: 'b2' }),
        employee({ id: 'e2', name: 'Beispiel, Ben', group: null, homeBuildingId: null }),
        employee({ id: 'e3', name: 'Alt, Otto', active: false, activeFrom: '2027-03-15' }),
      ],
      TEST_BUILDINGS,
    );
    expect(plan).toMatchObject({ scheduleId: '', month: '2027-03', status: 'PLANNING', days: [] });
    expect(plan.people).toEqual([
      {
        employeeId: 'e3',
        name: 'Alt, Otto',
        group: 'FACHKRAFT',
        homeStationCode: 'AB',
        active: false,
        activeFrom: '2027-03-15',
        activeUntil: null,
        balance: null,
        entries: [],
      },
      {
        employeeId: 'e2',
        name: 'Beispiel, Ben',
        group: null,
        homeStationCode: null,
        active: true,
        activeFrom: '2020-01-01',
        activeUntil: null,
        balance: null,
        entries: [],
      },
      {
        employeeId: 'e1',
        name: 'Muster, Anna',
        group: 'FACHKRAFT',
        homeStationCode: 'NB',
        active: true,
        activeFrom: '2020-01-01',
        activeUntil: null,
        balance: null,
        entries: [],
      },
    ]);
  });
});

describe('matchesName', () => {
  it('finds by any part of the name; case, umlauts and order do not matter', () => {
    expect(matchesName('Müller, Jürgen', 'muell')).toBe(true);
    expect(matchesName('Müller, Jürgen', 'jürgen müller')).toBe(true);
    expect(matchesName('Muster, Anna', 'ann')).toBe(true);
    expect(matchesName('Muster, Anna', 'ben')).toBe(false);
    expect(matchesName('Muster, Anna', '  ')).toBe(true);
  });
});
