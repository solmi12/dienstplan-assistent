import { candidate } from '../testing/test-replacement';
import { HttpErrorResponse } from '@angular/common/http';
import { orderCandidates, searchErrors } from './replacement';

describe('orderCandidates', () => {
  it("keeps the backend's order and splits off the last-resort candidates", () => {
    const { normal, lastResort } = orderCandidates([
      candidate({ employeeId: 'c', rank: 1 }),
      candidate({ employeeId: 'x', rank: 2, lastResort: true }),
      candidate({ employeeId: 'a', rank: 3 }),
      candidate({ employeeId: 'y', rank: 4, lastResort: true }),
    ]);
    expect(normal.map((c) => c.employeeId)).toEqual(['c', 'a']);
    expect(lastResort.map((c) => c.employeeId)).toEqual(['x', 'y']);
  });

  it('keeps candidates with lastResort false in the normal list', () => {
    expect(orderCandidates([candidate({ lastResort: false })])).toEqual({
      normal: [candidate({ lastResort: false })],
      lastResort: [],
    });
  });
});

describe('searchErrors', () => {
  const bad = (errors: object[], detail = 'x') =>
    new HttpErrorResponse({ status: 400, error: { detail, errors } });
  const days = ['2026-12-01', '2027-01-02'];

  it('puts "dates[i]" at the day that was sent at that place', () => {
    expect(
      searchErrors(bad([{ field: 'dates[1]', message: 'Für Januar 2027 gibt es keinen Plan' }]), days),
    ).toEqual({ days: { '2027-01-02': 'Für Januar 2027 gibt es keinen Plan' }, general: [] });
  });

  it('puts person and day-list errors at the selection, each message once', () => {
    expect(
      searchErrors(
        bad([
          { field: 'absentEmployeeId', message: 'Mitarbeiter nicht gefunden' },
          { field: 'dates', message: 'Höchstens 31 Tage auf einmal' },
          { field: 'dates', message: 'Höchstens 31 Tage auf einmal' },
        ]),
        days,
      ),
    ).toEqual({ days: {}, general: ['Mitarbeiter nicht gefunden', 'Höchstens 31 Tage auf einmal'] });
  });

  it('shows one general message without field errors (e.g. 403)', () => {
    expect(searchErrors(new HttpErrorResponse({ status: 403 }), days)).toEqual({
      days: {},
      general: ['Dafür fehlt Ihnen die Berechtigung (nur PDL).'],
    });
  });
});
