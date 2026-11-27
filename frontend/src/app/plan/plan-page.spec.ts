import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { CurrentUser } from '../auth/current-user';
import { TEST_BUILDINGS } from '../testing/test-employees';
import { todayIso } from '../shiftcodes/shift-code';
import { entry, schedule, schedulePerson } from '../testing/test-schedule';
import { shiftCode } from '../testing/test-shift-codes';
import { suggestMonth } from './plan-edit';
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

  const button = (text: string) =>
    [...el().querySelectorAll<HTMLButtonElement>('button')].find((b) => b.textContent?.trim() === text);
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
    // the PDL can select days of a person (edit mode); details below
    expect(el().querySelectorAll('app-month-grid button.sel-btn').length).toBe(2 * 31);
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

  it('says when there is no plan yet and offers import or a new month', async () => {
    http.expectOne(`${api}/schedules`).flush([]);
    http.expectOne((r) => r.url === `${api}/buildings`).flush(TEST_BUILDINGS);
    await settle();
    expect(el().textContent).toContain('Noch kein Dienstplan vorhanden');
    expect(el().querySelector('a')?.getAttribute('href')).toBe('/import');
    expect(button('Monat anlegen')).toBeTruthy();
  });

  // --- editing (PDL)

  const sel = (row: number, day: number) =>
    el().querySelectorAll('app-month-grid tbody tr')[row].querySelectorAll<HTMLButtonElement>('button.sel-btn')[day];
  const bar = () => el().querySelector('app-plan-edit-bar');
  /** Invented legend extract for the picker (codes as in docs/shift-codes.csv). */
  const CODES = [
    shiftCode({ id: 'c-f6', code: 'F6', category: 'FRUEH' }),
    shiftCode({ id: 'c-wf', code: 'WF', label: 'Wunsch Frei', category: 'MARKER' }),
    shiftCode({ id: 'c-ur', code: 'UR', label: 'Urlaub', category: 'ABWESEND' }),
  ];

  async function selectDays() {
    sel(0, 2).click(); // 3.12.
    fixture.detectChanges(); // the grid gets the selection back from the page
    sel(0, 4).dispatchEvent(new MouseEvent('click', { shiftKey: true, bubbles: true })); // to 5.12.
    fixture.detectChanges();
    const req = http.expectOne((r) => r.url === `${api}/shift-codes`);
    expect(req.request.params.get('date')).toBe('2026-12-03');
    req.flush(CODES);
    await settle();
  }

  function chooseCode(id: string) {
    const select = bar()!.querySelector('.field.code select') as HTMLSelectElement;
    select.value = id;
    select.dispatchEvent(new Event('change'));
    fixture.detectChanges();
  }

  it('selects days of a person and shows the bar with UR and WF first', async () => {
    await load();
    await selectDays();
    expect(bar()?.querySelector('h2')?.textContent).toBe('Muster, Anna: 3 Tage');
    const options = [...bar()!.querySelectorAll('.field.code option')].map((o) => o.textContent?.trim());
    expect(options).toEqual(['– Code wählen –', 'UR – Urlaub', 'WF – Wunsch Frei', 'F6 – Frühdienst']);
    expect(button('Eintragen')?.disabled).toBe(true); // no code yet
  });

  it('enters a code on the selected days, replaces the row and clears the selection', async () => {
    await load();
    await selectDays();
    chooseCode('c-ur');
    expect(bar()!.querySelector('.field.station')).toBeNull(); // Urlaub has no station
    button('Eintragen')!.click();
    const req = http.expectOne({ method: 'PUT', url: `${api}/schedules/2026-12/entries` });
    expect(req.request.body).toEqual({
      employeeId: 'e1',
      dates: ['2026-12-03', '2026-12-04', '2026-12-05'],
      shiftCodeId: 'c-ur',
      buildingId: null,
    });
    req.flush(
      schedulePerson({
        entries: ['2026-12-03', '2026-12-04', '2026-12-05'].map((date) =>
          entry({ date, code: 'UR', label: 'Urlaub', category: 'ABWESEND', stationCode: null, locked: true }),
        ),
      }),
    );
    await settle();
    expect(td(0, 2).textContent).toContain('UR');
    expect(td(0, 2).classList).toContain('locked');
    expect(td(0, 0).textContent).not.toContain('F6'); // the row is the saved one
    expect(bar()).toBeNull();
    expect(el().querySelector('td.in-selection')).toBeNull();
    expect(el().querySelector('.toast')?.textContent).toContain('Muster, Anna: 3 Tage gespeichert');
  });

  it('offers a station for a care shift and sends it; "Stammstation" sends none', async () => {
    await load();
    await selectDays();
    chooseCode('c-f6');
    const station = bar()!.querySelector('.field.station select') as HTMLSelectElement;
    expect([...station.options].map((o) => o.textContent?.trim())).toEqual(['Stammstation', 'Altbau (AB)', 'Neubau (NB)']);
    station.value = 'b2';
    station.dispatchEvent(new Event('change'));
    fixture.detectChanges();
    button('Eintragen')!.click();
    const req = http.expectOne({ method: 'PUT', url: `${api}/schedules/2026-12/entries` });
    expect(req.request.body).toMatchObject({ shiftCodeId: 'c-f6', buildingId: 'b2' });
    req.flush(schedulePerson({}));
    await settle();
  });

  it('clears the selected days with "Leeren"', async () => {
    await load();
    await selectDays();
    button('Leeren')!.click();
    const req = http.expectOne({ method: 'PUT', url: `${api}/schedules/2026-12/entries` });
    expect(req.request.body).toMatchObject({ shiftCodeId: null, buildingId: null });
    req.flush(schedulePerson({}));
    await settle();
  });

  it('shows problems at the bar and marks the day; nothing is saved', async () => {
    await load();
    await selectDays();
    chooseCode('c-ur');
    button('Eintragen')!.click();
    http.expectOne({ method: 'PUT', url: `${api}/schedules/2026-12/entries` }).flush(
      { detail: 'Tag 2: Testtext Tag', errors: [{ field: 'dates[1]', message: 'Testtext Tag' }] },
      { status: 400, statusText: 'Bad Request' },
    );
    await settle();
    expect(bar()!.querySelector('.errors')?.textContent).toContain('4.12.: Testtext Tag');
    expect(bar()!.textContent).toContain('Es wurde nichts gespeichert.');
    expect(td(0, 3).classList).toContain('flag');
    expect(td(0, 3).title).toBe('Testtext Tag');
    expect(td(0, 0).textContent).toContain('F6'); // row unchanged
  });

  it('"Auswahl aufheben" closes the bar', async () => {
    await load();
    await selectDays();
    button('Auswahl aufheben')!.click();
    fixture.detectChanges();
    expect(bar()).toBeNull();
    expect(el().querySelector('td.in-selection')).toBeNull();
  });

  it('shows a WBL everything read-only', async () => {
    isPdl.set(false);
    await load();
    expect(el().querySelector('button.sel-btn')).toBeNull();
    expect(button('Monat anlegen')).toBeUndefined();
  });

  it('finds people by name', async () => {
    await load();
    const search = el().querySelector('.field.search input') as HTMLInputElement;
    search.value = 'beisp';
    search.dispatchEvent(new Event('input'));
    fixture.detectChanges();
    expect([...el().querySelectorAll('app-month-grid .p-name')].map((n) => n.textContent)).toEqual(['Beispiel, Ben']);
    search.value = 'niemand';
    search.dispatchEvent(new Event('input'));
    fixture.detectChanges();
    expect(el().querySelector('.state')?.textContent).toContain('Niemand mit diesem Namen');
  });

  it('shows a month in planning with names and days only, without "Regeln prüfen"', async () => {
    http.expectOne(`${api}/schedules`).flush([{ ...months[0], status: 'PLANNING' }]);
    http.expectOne((r) => r.url === `${api}/buildings`).flush(TEST_BUILDINGS);
    await settle();
    http.expectOne(`${api}/schedules/2026-12`).flush(
      schedule({
        status: 'PLANNING',
        people: [schedulePerson({ entries: [], balance: null }), schedulePerson({ employeeId: 'e2', name: 'Beispiel, Ben', entries: [], balance: null })],
      }),
    );
    await settle();
    expect(el().querySelector('select option')?.textContent).toContain('Dezember 2026 – in Planung');
    expect(checkButton()).toBeUndefined();
    expect(el().querySelector('.planning-note')?.textContent).toContain('Die Regeln werden geprüft, wenn der');
    expect(el().querySelectorAll('app-month-grid tbody tr')).toHaveLength(2);
    expect(el().querySelector('app-month-grid td.num')).toBeNull();
    expect(el().querySelectorAll('app-month-grid thead th.num')).toHaveLength(0);
  });

  it('creates a month: suggests the next one without a plan, shows a refusal, then opens the new month', async () => {
    await load();
    button('Monat anlegen')!.click();
    fixture.detectChanges();
    const input = el().querySelector('.create input[type=month]') as HTMLInputElement;
    expect(input.value).toBe(suggestMonth(todayIso(), months));
    input.value = '2026-11';
    input.dispatchEvent(new Event('change'));
    button('Anlegen')!.click();
    const refused = http.expectOne({ method: 'POST', url: `${api}/schedules` });
    expect(refused.request.body).toEqual({ month: '2026-11' });
    refused.flush({ detail: 'Für November 2026 gibt es schon einen Plan' }, { status: 409, statusText: 'Conflict' });
    await settle();
    expect(el().querySelector('.create .error')?.textContent).toBe('Für November 2026 gibt es schon einen Plan');

    input.value = '2027-03';
    input.dispatchEvent(new Event('change'));
    button('Anlegen')!.click();
    http.expectOne({ method: 'POST', url: `${api}/schedules` }).flush(schedule({ month: '2027-03', status: 'PLANNING', days: [] }));
    await settle();
    http.expectOne(`${api}/schedules`).flush([{ ...months[0], month: '2027-03', status: 'PLANNING' }, ...months]);
    http.expectOne(`${api}/schedules/2027-03`).flush(schedule({ month: '2027-03', status: 'PLANNING', days: [] }));
    await settle();
    expect(el().querySelector('.create')).toBeNull();
    expect((el().querySelector('.controls select') as HTMLSelectElement).value).toBe('2027-03');
    expect(el().querySelector('.toast')?.textContent).toContain('März 2027 angelegt');
  });
});
