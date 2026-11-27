import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { CurrentUser } from '../auth/current-user';
import { TEST_BUILDINGS } from '../testing/test-employees';
import { schedule } from '../testing/test-schedule';
import { TEST_SETTINGS, provideTestSettings } from '../testing/test-settings';
import { violation } from '../testing/test-violations';
import { PlanPage } from './plan-page';

describe('PlanPage', () => {
  let fixture: ComponentFixture<PlanPage>;
  let http: HttpTestingController;
  const api = TEST_SETTINGS.apiUrl;
  const el = () => fixture.nativeElement as HTMLElement;
  const isPdl = signal(true);
  const months = [
    { scheduleId: 's1', month: '2026-12', status: 'CHOSEN', createdAt: '2026-11-26T10:00:00Z', people: 2, entries: 3 },
    { scheduleId: 's0', month: '2026-11', status: 'CHOSEN', createdAt: '2026-11-25T10:00:00Z', people: 2, entries: 3 },
  ];

  beforeEach(() => {
    isPdl.set(true);
    TestBed.configureTestingModule({
      imports: [PlanPage],
      providers: [
        provideRouter([]),
        provideHttpClient(),
        provideHttpClientTesting(),
        provideTestSettings(),
        { provide: CurrentUser, useValue: { isPdl } },
      ],
    });
    http = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(PlanPage);
    fixture.detectChanges();
  });

  afterEach(() => http.verify());

  /** Lets the answer arrive and the effects run, then renders. */
  async function settle() {
    await new Promise((resolve) => setTimeout(resolve));
    fixture.detectChanges();
    await new Promise((resolve) => setTimeout(resolve));
    fixture.detectChanges();
  }

  async function load() {
    http.expectOne(`${api}/schedules`).flush(months);
    http.expectOne((r) => r.url === `${api}/buildings`).flush(TEST_BUILDINGS);
    await settle();
    http.expectOne(`${api}/schedules/2026-12`).flush(schedule());
    await settle();
  }

  const checkButton = () =>
    [...el().querySelectorAll<HTMLButtonElement>('button')].find((b) => b.textContent?.includes('prüfen'))!;
  const td = (row: number, day: number) =>
    el().querySelectorAll('app-month-grid tbody tr')[row].querySelectorAll<HTMLElement>('td.day')[day];

  it('shows the newest month read-only: people with group, station and balance, locked cells marked', async () => {
    await load();
    expect((el().querySelector('select') as HTMLSelectElement).value).toBe('2026-12');
    const rows = el().querySelectorAll('app-month-grid tbody tr');
    expect(rows.length).toBe(2);
    expect(rows[0].querySelector('.p-sub')?.textContent).toContain('AB');
    expect(rows[1].querySelector('.match')?.textContent).toContain('Gruppe fehlt');
    expect([...rows[0].querySelectorAll('td.num')].map((c) => c.textContent?.trim())).toEqual([
      '154,00',
      '-2,50',
      '150,00',
      '-6,50',
    ]);
    expect(td(0, 0).textContent).toContain('F6');
    expect(td(0, 1).classList).toContain('locked'); // UR is a fixed entry
    expect(el().querySelector('app-month-grid button.cell-btn')).toBeNull(); // nothing to click or edit
  });

  it('checks the month and marks the cells: hard red, soft amber, shift problems on the day', async () => {
    await load();
    checkButton().click();
    const req = http.expectOne({ method: 'POST', url: `${api}/rule-check` });
    expect(req.request.body.from).toBe('2026-12-01');
    expect(req.request.body.to).toBe('2026-12-31');
    expect(req.request.body.assignments).toContainEqual({
      employeeId: 'e1',
      date: '2026-12-01',
      shiftCodeId: 'c-f6',
      buildingId: 'b1',
    });
    req.flush({
      hardCount: 2,
      softCount: 1,
      violations: [
        violation({ employeeId: 'e1', date: '2026-12-01', message: 'Testtext hart' }),
        violation({ employeeId: 'e2', date: '2026-12-01', strength: 'SOFT', rule: 'IDEAL_STAFF', message: 'Testtext weich' }),
        violation({ employeeId: null, buildingId: 'b1', date: '2026-12-03', rule: 'MIN_STAFF', message: 'Testtext Tag' }),
      ],
    });
    await settle();
    expect(el().querySelector('.summary')?.textContent).toContain('3 Verstöße: 2 hart, 1 weich');
    expect(td(0, 0).classList).toContain('hard');
    expect(td(0, 0).title).toBe('Harter Verstoß: Testtext hart');
    expect(td(1, 0).classList).toContain('soft');
    expect(el().querySelectorAll('app-month-grid thead th.day')[2].classList).toContain('hard');
    expect(el().querySelector('app-violation-list')).not.toBeNull();
    expect(el().querySelector('.legend')?.textContent).toContain('Harter Verstoß');
    expect(checkButton().textContent).toContain('Erneut prüfen');
  });

  it('says when the month keeps every rule', async () => {
    await load();
    checkButton().click();
    http.expectOne(`${api}/rule-check`).flush({ hardCount: 0, softCount: 0, violations: [] });
    await settle();
    expect(el().querySelector('.summary')?.textContent).toContain('Keine Verstöße');
    expect(el().querySelector('app-violation-list')).toBeNull();
  });

  it('forgets the check when another month is chosen', async () => {
    await load();
    checkButton().click();
    http.expectOne(`${api}/rule-check`).flush({ hardCount: 1, softCount: 0, violations: [violation({})] });
    await settle();
    const select = el().querySelector('select') as HTMLSelectElement;
    select.value = '2026-11';
    select.dispatchEvent(new Event('change'));
    fixture.detectChanges();
    http.expectOne(`${api}/schedules/2026-11`).flush(schedule({ month: '2026-11', days: [] }));
    await settle();
    expect(el().querySelector('.summary')).toBeNull();
    expect(el().querySelector('td.hard')).toBeNull();
    expect(checkButton().textContent?.trim()).toBe('Regeln prüfen');
  });

  it('lets a WBL check too, and shows a failed check', async () => {
    isPdl.set(false);
    await load();
    checkButton().click();
    http.expectOne(`${api}/rule-check`).flush('x', { status: 500, statusText: 'Error' });
    await settle();
    expect(el().querySelector('.check-error')?.textContent).toContain('Die Regelprüfung hat nicht geklappt');
  });

  it('says when nothing is imported yet', async () => {
    http.expectOne(`${api}/schedules`).flush([]);
    http.expectOne((r) => r.url === `${api}/buildings`).flush(TEST_BUILDINGS);
    await settle();
    expect(el().textContent).toContain('Noch kein Dienstplan importiert');
    expect(el().querySelector('a')?.getAttribute('href')).toBe('/import');
  });
});
