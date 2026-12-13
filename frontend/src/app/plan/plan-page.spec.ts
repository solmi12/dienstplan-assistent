import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { computed, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { CurrentUser } from '../auth/current-user';
import { TEST_BUILDINGS, employee } from '../testing/test-employees';
import { todayIso } from '../shiftcodes/shift-code';
import { entry, schedule, schedulePerson } from '../testing/test-schedule';
import { shiftCode } from '../testing/test-shift-codes';
import { TEST_SETTINGS, provideTestSettings } from '../testing/test-settings';
import { violation } from '../testing/test-violations';
import { generated, openSlot, suggestion } from '../testing/test-suggestion';
import { PlanPage } from './plan-page';
import { GenerateJob, Suggestion } from './suggestion';

describe('PlanPage', () => {
  let fixture: ComponentFixture<PlanPage>;
  let http: HttpTestingController;
  const api = TEST_SETTINGS.apiUrl;
  const el = () => fixture.nativeElement as HTMLElement;
  const isPdl = signal(true);
  /** A WBL to whom the PDL gave "Plan bearbeiten". */
  const wblMayEdit = signal(false);
  const canEditPlan = computed(() => isPdl() || wblMayEdit());
  const months = [
    {
      scheduleId: 's1',
      month: '2026-12',
      status: 'CHOSEN',
      createdAt: '2026-11-26T10:00:00Z',
      people: 2,
      entries: 3,
    },
    {
      scheduleId: 's0',
      month: '2026-11',
      status: 'CHOSEN',
      createdAt: '2026-11-25T10:00:00Z',
      people: 2,
      entries: 3,
    },
  ];

  beforeEach(() => {
    isPdl.set(true);
    wblMayEdit.set(false);
    TestBed.configureTestingModule({
      imports: [PlanPage],
      providers: [
        provideRouter([]),
        provideHttpClient(),
        provideHttpClientTesting(),
        provideTestSettings(),
        { provide: CurrentUser, useValue: { isPdl, canEditPlan } },
      ],
    });
    http = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(PlanPage);
    fixture.componentInstance.pollMs = 0;
    fixture.detectChanges();
  });

  /** The counter rows' request (own test below); answered with "no staffing set" where a test does not care. */
  const countUrl = `${api}/rule-check/staffing-count`;
  afterEach(() => {
    for (const r of http.match(countUrl)) if (!r.cancelled) r.flush({ lines: [], days: [] });
    http.verify();
  });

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
    [...el().querySelectorAll<HTMLButtonElement>('button')].find(
      (b) => b.textContent?.trim() === text,
    );
  const checkButton = () =>
    [...el().querySelectorAll<HTMLButtonElement>('button')].find((b) =>
      b.textContent?.includes('prüfen'),
    )!;
  const pickerValue = () => el().querySelector('app-month-picker .toggle .value')?.textContent;
  /** Opens the picker, moves to the year and clicks the month. */
  function pickMonth(month: string) {
    el().querySelector<HTMLButtonElement>('app-month-picker .toggle')!.click();
    fixture.detectChanges();
    const year = () => Number(el().querySelector('app-month-picker .year .y')!.textContent);
    const arrows = el().querySelectorAll<HTMLButtonElement>('app-month-picker .year .arrow');
    while (year() !== Number(month.slice(0, 4))) {
      arrows[year() < Number(month.slice(0, 4)) ? 1 : 0].click();
      fixture.detectChanges();
    }
    el()
      .querySelector<HTMLButtonElement>(`app-month-picker button.month[data-month="${month}"]`)!
      .click();
    fixture.detectChanges();
  }
  const td = (row: number, day: number) =>
    el().querySelectorAll('app-month-grid tbody tr')[row].querySelectorAll<HTMLElement>('td.day')[
      day
    ];

  it('shows the newest month read-only: people with group, station and balance, locked cells marked', async () => {
    await load();
    expect(pickerValue()).toBe('Dezember 2026');
    expect(el().querySelector('.no-plan')).toBeNull();
    const rows = el().querySelectorAll('app-month-grid tbody tr');
    expect(rows.length).toBe(2);
    expect(rows[0].querySelector('.p-sub')?.textContent?.trim()).toBe('Fachkraft');
    expect(rows[0].querySelector('.station-btn')?.textContent?.trim()).toBe('AB'); // own station column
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
        violation({
          rule: 'REST_TIME',
          employeeId: 'e1',
          date: '2026-12-01',
          message: 'Testtext hart',
        }),
        violation({
          employeeId: 'e2',
          date: '2026-12-01',
          strength: 'SOFT',
          rule: 'IDEAL_STAFF',
          message: 'Testtext weich',
        }),
        violation({
          employeeId: null,
          buildingId: 'b1',
          date: '2026-12-03',
          rule: 'MIN_STAFF',
          message: 'Testtext Tag',
        }),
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
    http
      .expectOne(`${api}/rule-check`)
      .flush({ hardCount: 1, softCount: 0, violations: [violation({})] });
    await settle();
    pickMonth('2026-11');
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
    expect(el().querySelector('.check-error')?.textContent).toContain(
      'Die Regelprüfung hat nicht geklappt',
    );
  });

  it('without any plan opens this month for the PDL: everyone active in it, note with import link', async () => {
    http.expectOne(`${api}/schedules`).flush([]);
    http.expectOne((r) => r.url === `${api}/buildings`).flush(TEST_BUILDINGS);
    await settle();
    const req = http.expectOne((r) => r.url === `${api}/employees`);
    expect(req.request.params.get('month')).toBe(todayIso().slice(0, 7));
    req.flush([employee({ id: 'e1', name: 'Muster, Anna' })]);
    await settle();
    expect(el().querySelector('.no-plan')?.textContent).toContain(
      'Der Plan wird mit dem ersten Eintrag',
    );
    expect(el().querySelector('.no-plan a')?.getAttribute('href')).toBe('/import');
    expect([...el().querySelectorAll('app-month-grid .p-name')].map((n) => n.textContent)).toEqual([
      'Muster, Anna',
    ]);
    expect(el().querySelectorAll('app-month-grid thead th.day')).toHaveLength(
      new Date(Number(todayIso().slice(0, 4)), Number(todayIso().slice(5, 7)), 0).getDate(),
    );
    expect(checkButton()).toBeUndefined();
    expect(button('Monat anlegen')).toBeUndefined();
  });

  it('shows a WBL that a month has no plan, without names', async () => {
    isPdl.set(false);
    await load();
    pickMonth('2028-02');
    await settle(); // no request: the WBL does not plan
    expect(pickerValue()).toBe('Februar 2028');
    expect(el().querySelector('.no-plan')?.textContent).toContain(
      'Für Februar 2028 gibt es noch keinen Plan.',
    );
    expect(el().querySelector('app-month-grid')).toBeNull();
  });

  // --- editing (PDL)

  const sel = (row: number, day: number) =>
    el()
      .querySelectorAll('app-month-grid tbody tr')
      [row].querySelectorAll<HTMLButtonElement>('button.sel-btn')[day];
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
    const options = [...bar()!.querySelectorAll('.field.code option')].map((o) =>
      o.textContent?.trim(),
    );
    expect(options).toEqual([
      '– Code wählen –',
      'UR – Urlaub',
      'WF – Wunsch Frei',
      'F6 – Frühdienst',
    ]);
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
          entry({
            date,
            code: 'UR',
            label: 'Urlaub',
            category: 'ABWESEND',
            stationCode: null,
            locked: true,
          }),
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

  it('runs a shown rule check again after an entry is saved (live check), not when none is shown', async () => {
    await load();
    checkButton().click();
    http
      .expectOne(`${api}/rule-check`)
      .flush({ hardCount: 1, softCount: 0, violations: [violation({})] });
    await settle();
    await selectDays();
    chooseCode('c-ur');
    button('Eintragen')!.click();
    http.expectOne({ method: 'PUT', url: `${api}/schedules/2026-12/entries` }).flush(
      schedulePerson({
        entries: [
          entry({
            date: '2026-12-03',
            shiftCodeId: 'c-ur',
            code: 'UR',
            category: 'ABWESEND',
            stationCode: null,
          }),
        ],
      }),
    );
    await settle();
    const again = http.expectOne({ method: 'POST', url: `${api}/rule-check` });
    expect(again.request.body.assignments).toContainEqual({
      employeeId: 'e1',
      date: '2026-12-03',
      shiftCodeId: 'c-ur',
      buildingId: null,
    }); // the saved row is checked
    again.flush({ hardCount: 0, softCount: 0, violations: [] });
    await settle();
    expect(el().querySelector('.summary')?.textContent).toContain('Keine Verstöße');
  });

  it('does not start a check by itself when none was shown', async () => {
    await load();
    await selectDays();
    chooseCode('c-ur');
    button('Eintragen')!.click();
    http
      .expectOne({ method: 'PUT', url: `${api}/schedules/2026-12/entries` })
      .flush(schedulePerson({ entries: [] }));
    await settle();
    http.expectNone(`${api}/rule-check`);
    expect(el().querySelector('.summary')).toBeNull();
  });

  it('offers a station for a care shift and sends it; "Stammstation" sends none', async () => {
    await load();
    await selectDays();
    chooseCode('c-f6');
    const station = bar()!.querySelector('.field.station select') as HTMLSelectElement;
    expect([...station.options].map((o) => o.textContent?.trim())).toEqual([
      'Stammstation',
      'Altbau (AB)',
      'Neubau (NB)',
    ]);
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
    http
      .expectOne({ method: 'PUT', url: `${api}/schedules/2026-12/entries` })
      .flush(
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
    expect([...el().querySelectorAll('app-month-grid .p-name')].map((n) => n.textContent)).toEqual([
      'Beispiel, Ben',
    ]);
    search.value = 'niemand';
    search.dispatchEvent(new Event('input'));
    fixture.detectChanges();
    expect(el().querySelector('.state')?.textContent).toContain('Niemand mit diesem Namen');
  });

  it('shows balances the app calculated in a month in planning: italic, "berechnet", legend', async () => {
    http.expectOne(`${api}/schedules`).flush([{ ...months[0], status: 'PLANNING' }]);
    http.expectOne((r) => r.url === `${api}/buildings`).flush(TEST_BUILDINGS);
    await settle();
    http.expectOne(`${api}/schedules/2026-12`).flush(
      schedule({
        status: 'PLANNING',
        people: [
          schedulePerson({
            balance: { soll: 160, saldoVm: -6.5, ist: 150, saldo: -16.5, calculated: true },
          }),
          schedulePerson({ employeeId: 'e2', name: 'Beispiel, Ben', entries: [], balance: null }),
        ],
      }),
    );
    await settle();
    expect(el().querySelectorAll('app-month-grid thead th.num')).toHaveLength(4);
    const cells = el().querySelectorAll('app-month-grid tbody tr')[0].querySelectorAll('td.num');
    expect([...cells].map((c) => c.textContent?.trim())).toEqual([
      '160,00',
      '-6,50',
      '150,00',
      '-16,50',
    ]);
    expect(cells[0].classList).toContain('calc');
    expect(cells[0].getAttribute('title')).toBe('berechnet');
    expect(el().querySelector('.legend')?.textContent).toContain('Soll / Saldo berechnet');
  });

  it('marks nothing as calculated in an imported month', async () => {
    await load();
    expect(el().querySelector('td.num.calc')).toBeNull();
    expect(el().querySelector('.legend')?.textContent).not.toContain('berechnet');
  });

  it('shows a month in planning with names and days only, without "Regeln prüfen"', async () => {
    http.expectOne(`${api}/schedules`).flush([{ ...months[0], status: 'PLANNING' }]);
    http.expectOne((r) => r.url === `${api}/buildings`).flush(TEST_BUILDINGS);
    await settle();
    http.expectOne(`${api}/schedules/2026-12`).flush(
      schedule({
        status: 'PLANNING',
        people: [
          schedulePerson({ entries: [], balance: null }),
          schedulePerson({ employeeId: 'e2', name: 'Beispiel, Ben', entries: [], balance: null }),
        ],
      }),
    );
    await settle();
    expect(el().querySelector('app-month-picker .toggle .mark')?.textContent).toBe('in Planung');
    expect(checkButton()).toBeUndefined();
    expect(el().querySelector('.planning-note')?.textContent).toContain(
      'Die Regeln werden geprüft, wenn der',
    );
    expect(el().querySelectorAll('app-month-grid tbody tr')).toHaveLength(2);
    expect(el().querySelector('app-month-grid td.num')).toBeNull();
    expect(el().querySelectorAll('app-month-grid thead th.num')).toHaveLength(0);
  });

  // --- a month without a plan (any month and year)

  const PEOPLE = [
    employee({ id: 'e1', name: 'Muster, Anna' }),
    employee({ id: 'e2', name: 'Beispiel, Ben', group: null }),
  ];
  const FEB = Array.from({ length: 29 }, (_, i) => `2028-02-${String(i + 1).padStart(2, '0')}`);
  const urlaub = (dates: string[]) =>
    dates.map((date) =>
      entry({
        date,
        code: 'UR',
        label: 'Urlaub',
        category: 'ABWESEND',
        stationCode: null,
        locked: true,
      }),
    );

  /** Picks Februar 2028 (15 months ahead of November 2026), selects 3.–4.2. of "Beispiel, Ben", chooses UR. */
  async function enterUrlaubIn2028() {
    await load();
    pickMonth('2028-02');
    const req = http.expectOne((r) => r.url === `${api}/employees`);
    expect(req.request.params.get('month')).toBe('2028-02');
    req.flush(PEOPLE);
    await settle();
    expect(pickerValue()).toBe('Februar 2028');
    expect(el().querySelectorAll('app-month-grid thead th.day')).toHaveLength(29);
    sel(0, 2).click();
    fixture.detectChanges();
    sel(0, 3).dispatchEvent(new MouseEvent('click', { shiftKey: true, bubbles: true }));
    fixture.detectChanges();
    http
      .expectOne((r) => r.url === `${api}/shift-codes` && r.params.get('date') === '2028-02-03')
      .flush(CODES);
    await settle();
    expect(button('Leeren')?.disabled).toBe(true); // nothing to clear yet
    chooseCode('c-ur');
    button('Eintragen')!.click();
  }

  /** After the save: the month list comes again (now with 2028-02), then the plan of 2028-02. */
  async function reloadAfterSave(people: ReturnType<typeof schedulePerson>[]) {
    http
      .expectOne(`${api}/schedules`)
      .flush([{ ...months[0], scheduleId: 's9', month: '2028-02', status: 'PLANNING' }, ...months]);
    await settle();
    http
      .expectOne(`${api}/schedules/2028-02`)
      .flush(
        schedule({ scheduleId: 's9', month: '2028-02', status: 'PLANNING', days: FEB, people }),
      );
    await settle();
  }

  it('creates the plan of a month 15 months ahead on the first "Eintragen", saves there and shows it after reload', async () => {
    await enterUrlaubIn2028();
    const post = http.expectOne({ method: 'POST', url: `${api}/schedules` });
    expect(post.request.body).toEqual({ month: '2028-02' });
    post.flush(
      schedule({ scheduleId: 's9', month: '2028-02', status: 'PLANNING', days: FEB, people: [] }),
    );
    await settle();
    const put = http.expectOne({ method: 'PUT', url: `${api}/schedules/2028-02/entries` });
    expect(put.request.body).toEqual({
      employeeId: 'e2',
      dates: ['2028-02-03', '2028-02-04'],
      shiftCodeId: 'c-ur',
      buildingId: null,
    });
    const ben = schedulePerson({
      employeeId: 'e2',
      name: 'Beispiel, Ben',
      group: null,
      homeStationCode: 'AB',
      balance: null,
      entries: urlaub(['2028-02-03', '2028-02-04']),
    });
    put.flush(ben);
    await settle();
    expect(td(0, 2).textContent).toContain('UR'); // at once, before the reload
    expect(el().querySelector('.toast')?.textContent).toContain(
      'Beispiel, Ben: 2 Tage gespeichert',
    );

    await reloadAfterSave([ben, schedulePerson({ entries: [], balance: null })]);
    expect(pickerValue()).toBe('Februar 2028');
    expect(el().querySelector('app-month-picker .toggle .mark')?.textContent).toBe('in Planung');
    expect(el().querySelector('.no-plan')).toBeNull();
    expect(el().querySelector('.planning-note')).toBeTruthy();
    expect(td(0, 2).textContent).toContain('UR');
    expect(td(0, 3).classList).toContain('locked');

    // the next entry goes straight to PUT: the plan exists now
    sel(1, 9).click();
    fixture.detectChanges();
    http.expectOne((r) => r.url === `${api}/shift-codes`).flush(CODES);
    await settle();
    chooseCode('c-wf');
    button('Eintragen')!.click();
    http.expectNone({ method: 'POST', url: `${api}/schedules` });
    http
      .expectOne({ method: 'PUT', url: `${api}/schedules/2028-02/entries` })
      .flush(schedulePerson({ balance: null, entries: [] }));
    await settle();

    // and the current month has nothing of it
    pickMonth('2026-12');
    http.expectOne(`${api}/schedules/2026-12`).flush(schedule());
    await settle();
    expect(pickerValue()).toBe('Dezember 2026');
    expect(td(0, 2).textContent).not.toContain('UR'); // 3.12. stays empty: the Urlaub went to 3.2.2028
  });

  it("a month opened meanwhile (POST 409) is saved anyway, then the month is loaded with everyone's entries", async () => {
    await enterUrlaubIn2028();
    http
      .expectOne({ method: 'POST', url: `${api}/schedules` })
      .flush(
        { detail: 'Für Februar 2028 gibt es schon einen Plan' },
        { status: 409, statusText: 'Conflict' },
      );
    await settle();
    const ben = schedulePerson({
      employeeId: 'e2',
      name: 'Beispiel, Ben',
      group: null,
      balance: null,
      entries: urlaub(['2028-02-03', '2028-02-04']),
    });
    http.expectOne({ method: 'PUT', url: `${api}/schedules/2028-02/entries` }).flush(ben);
    await settle();
    expect(bar()).toBeNull();
    expect(el().querySelector('.errors')).toBeNull();
    // the colleague's Wunschfrei on 1.2. appears after the reload
    const anna = schedulePerson({
      balance: null,
      entries: [
        entry({
          date: '2028-02-01',
          code: 'WF',
          label: 'Wunsch Frei',
          category: 'MARKER',
          stationCode: null,
          locked: true,
        }),
      ],
    });
    await reloadAfterSave([ben, anna]);
    expect(td(0, 2).textContent).toContain('UR');
    expect(td(1, 0).textContent).toContain('WF');
  });

  it('shows another refusal of the POST at the bar; nothing is saved', async () => {
    await enterUrlaubIn2028();
    http
      .expectOne({ method: 'POST', url: `${api}/schedules` })
      .flush('x', { status: 500, statusText: 'Error' });
    await settle();
    http.expectNone({ method: 'PUT', url: `${api}/schedules/2028-02/entries` });
    expect(bar()!.textContent).toContain('Es wurde nichts gespeichert.');
    expect(el().querySelector('.no-plan')).toBeTruthy();
  });

  it('greys out the days outside "Aktiv ab / bis": not selectable, a Shift range skips them', async () => {
    await load();
    pickMonth('2028-02');
    http
      .expectOne((r) => r.url === `${api}/employees`)
      .flush([
        employee({
          id: 'e2',
          name: 'Beispiel, Ben',
          activeFrom: '2028-02-10',
          activeUntil: '2028-02-20',
        }),
      ]);
    await settle();
    expect(td(0, 8).classList).toContain('outside'); // 9.2.
    expect(td(0, 8).title).toBe('Nicht aktiv (aktiv ab 10.02.2028)');
    expect(td(0, 8).querySelector('button')).toBeNull();
    expect(td(0, 9).classList).not.toContain('outside'); // 10.2.
    expect(td(0, 20).title).toBe('Nicht aktiv (aktiv bis 20.02.2028)'); // 21.2.
    expect(el().querySelectorAll('app-month-grid tbody button.sel-btn')).toHaveLength(11);

    td(0, 19).querySelector('button')!.click(); // 20.2.
    fixture.detectChanges();
    http.expectOne((r) => r.url === `${api}/shift-codes`).flush(CODES);
    await settle();
    expect(bar()?.querySelector('h2')?.textContent).toBe('Beispiel, Ben: 1 Tag');
  });

  // --- plan suggestion (M6 step 1)

  const generateUrl = (month: string) => `${api}/schedules/${month}/generate-job`;
  /** The job as GET gives it at the end (a POST in the tests may answer DONE at once). */
  const jobDone = (result: Suggestion): GenerateJob => ({
    jobId: 'j1',
    month: result.month,
    status: 'DONE',
    run: 3,
    runs: 3,
    percent: 100,
    result,
  });

  it('suggests a plan: tinted shifts on top of the plan, open places, its rule check; nothing editable; Verwerfen', async () => {
    await load();
    button('Plan vorschlagen')!.click();
    fixture.detectChanges();
    expect(el().querySelector('.generating')?.textContent).toContain('Plan wird berechnet');
    expect(button('Berechnet …')?.disabled).toBe(true);
    expect(el().querySelector('button.sel-btn')).toBeNull(); // no editing while it runs
    const req = http.expectOne({ method: 'POST', url: generateUrl('2026-12') });
    req.flush(
      jobDone(
        suggestion({
          score: { hard: 0, ask: 0, soft: 1 },
          generated: [
            generated({}),
            generated({ employeeId: 'e2', date: '2026-12-05', code: 'N', category: 'NACHT' }),
          ],
          openSlots: [openSlot()],
          ruleCheck: {
            hardCount: 0,
            softCount: 1,
            violations: [
              violation({
                rule: 'IDEAL_STAFF',
                strength: 'SOFT',
                date: '2026-12-03',
                message: 'Testtext weich',
              }),
            ],
          },
        }),
      ),
    );
    await settle();
    expect(el().querySelector('.generating')).toBeNull();
    const box = el().querySelector('.suggestion')!;
    expect(box.querySelector('h2')?.textContent).toBe('Vorschlag für Dezember 2026');
    expect(box.querySelector('.sug-score')?.textContent).toBe('keine harten Verstöße · 1 weicher');
    expect(td(0, 2).classList).not.toContain('ask');
    expect([...box.querySelectorAll('.open-slots li')].map((li) => li.textContent?.trim())).toEqual(
      ['Offen: Do 10.12. Früh, Fachkraft (AB)'],
    );
    expect(button('Übernehmen')).toBeTruthy();
    expect(el().querySelector('.variants')).toBeNull(); // only one variant

    expect(td(0, 2).textContent).toContain('S1');
    expect(td(0, 2).classList).toContain('suggested');
    expect(td(0, 2).classList).toContain('soft'); // the suggestion's rule check
    expect(td(0, 0).classList).not.toContain('suggested'); // F6 from the plan
    expect(td(0, 1).classList).toContain('locked'); // UR stays as it is
    expect(td(1, 4).classList).toContain('suggested');
    expect(el().querySelector('.legend')?.textContent).toContain('Vom Vorschlag');
    expect(el().querySelector('.legend')?.textContent).not.toContain('Ausgewählt');
    expect(el().querySelector('button.sel-btn')).toBeNull();
    expect(el().querySelectorAll('app-month-grid thead th.num')).toHaveLength(0); // no old Soll / Ist
    expect(checkButton()).toBeUndefined();
    expect(el().querySelector('app-violation-list')?.textContent).toContain('Testtext weich');
    expect(button('Neu vorschlagen')).toBeTruthy();

    button('Verwerfen')!.click();
    fixture.detectChanges();
    expect(el().querySelector('.suggestion')).toBeNull();
    expect(td(0, 2).textContent).not.toContain('S1');
    expect(el().querySelector('td.suggested')).toBeNull();
    expect(el().querySelector('button.sel-btn')).toBeTruthy();
    expect(el().querySelectorAll('app-month-grid thead th.num')).toHaveLength(4);
    expect(el().querySelector('app-violation-list')).toBeNull();
  });

  it('a month without a plan is opened first (409 = already open), then the suggestion is shown on it', async () => {
    await load();
    pickMonth('2028-02');
    http.expectOne((r) => r.url === `${api}/employees`).flush(PEOPLE);
    await settle();
    button('Plan vorschlagen')!.click();
    fixture.detectChanges();
    const open = http.expectOne({ method: 'POST', url: `${api}/schedules` });
    expect(open.request.body).toEqual({ month: '2028-02' });
    open.flush(
      { detail: 'Für Februar 2028 gibt es schon einen Plan' },
      { status: 409, statusText: 'Conflict' },
    );
    await settle();
    // the names stay while the new plan loads
    expect(el().querySelectorAll('app-month-grid tbody tr')).toHaveLength(2);
    http
      .expectOne(`${api}/schedules`)
      .flush([{ ...months[0], scheduleId: 's9', month: '2028-02', status: 'PLANNING' }, ...months]);
    await settle();
    http.expectOne({ method: 'POST', url: generateUrl('2028-02') }).flush(
      jobDone(
        suggestion({
          month: '2028-02',
          generated: [generated({ employeeId: 'e2', date: '2028-02-03' })],
        }),
      ),
    );
    await settle();
    http.expectOne(`${api}/schedules/2028-02`).flush(
      schedule({
        scheduleId: 's9',
        month: '2028-02',
        status: 'PLANNING',
        days: FEB,
        people: [
          schedulePerson({
            employeeId: 'e2',
            name: 'Beispiel, Ben',
            balance: null,
            entries: urlaub(['2028-02-01']),
          }),
          schedulePerson({ balance: null, entries: [] }),
        ],
      }),
    );
    await settle();
    expect(el().querySelector('.suggestion h2')?.textContent).toBe('Vorschlag für Februar 2028');
    expect(td(0, 0).textContent).toContain('UR'); // the PDL's Urlaub
    expect(td(0, 0).classList).not.toContain('suggested');
    expect(td(0, 2).classList).toContain('suggested');
  });

  it('shows why no suggestion came, and keeps the plan editable', async () => {
    await load();
    button('Plan vorschlagen')!.click();
    http
      .expectOne({ method: 'POST', url: generateUrl('2026-12') })
      .flush({ detail: 'Testtext Planer' }, { status: 500, statusText: 'Error' });
    await settle();
    expect(el().querySelector('.check-error')?.textContent).toContain('Kein Vorschlag:');
    expect(el().querySelector('.suggestion')).toBeNull();
    expect(el().querySelector('button.sel-btn')).toBeTruthy();
  });

  it('runs in the background: shows which suggestion is computed and the percent until it is done', async () => {
    await load();
    button('Plan vorschlagen')!.click();
    const running = (run: number, percent: number): GenerateJob => ({
      jobId: 'j1',
      month: '2026-12',
      status: 'RUNNING',
      run,
      runs: 3,
      percent,
    });
    http.expectOne({ method: 'POST', url: generateUrl('2026-12') }).flush(running(0, 0));
    await settle();
    expect(el().querySelector('.generating')?.textContent).toContain('Plan wird vorbereitet');
    http.expectOne({ method: 'GET', url: generateUrl('2026-12') }).flush(running(2, 45));
    await settle();
    expect(el().querySelector('.generating')?.textContent).toContain(
      'Vorschlag 2 von 3 wird berechnet … 45 %',
    );
    expect((el().querySelector('.generating .bar span') as HTMLElement).style.width).toBe('45%');
    expect(button('Berechnet …')?.disabled).toBe(true);
    http.expectOne({ method: 'GET', url: generateUrl('2026-12') }).flush(jobDone(suggestion()));
    await settle();
    expect(el().querySelector('.generating')).toBeNull();
    expect(el().querySelector('.suggestion h2')?.textContent).toBe('Vorschlag für Dezember 2026');
  });

  it('a failed job shows the backend text, and the plan stays editable', async () => {
    await load();
    button('Plan vorschlagen')!.click();
    http.expectOne({ method: 'POST', url: generateUrl('2026-12') }).flush({
      jobId: 'j1',
      month: '2026-12',
      status: 'RUNNING',
      run: 1,
      runs: 3,
      percent: 10,
    } satisfies GenerateJob);
    await settle();
    http.expectOne({ method: 'GET', url: generateUrl('2026-12') }).flush({
      jobId: 'j1',
      month: '2026-12',
      status: 'FAILED',
      run: 1,
      runs: 3,
      percent: 100,
      error: { status: 400, detail: 'Testtext kein Code' },
    } satisfies GenerateJob);
    await settle();
    expect(el().querySelector('.check-error')?.textContent).toContain(
      'Kein Vorschlag: Testtext kein Code',
    );
    expect(el().querySelector('.generating')).toBeNull();
    expect(el().querySelector('button.sel-btn')).toBeTruthy();
  });

  it('forgets the suggestion when another month is chosen; the WBL never gets the button', async () => {
    await load();
    button('Plan vorschlagen')!.click();
    http.expectOne({ method: 'POST', url: generateUrl('2026-12') }).flush(jobDone(suggestion()));
    await settle();
    pickMonth('2026-11');
    http.expectOne(`${api}/schedules/2026-11`).flush(schedule({ month: '2026-11', days: [] }));
    await settle();
    expect(el().querySelector('.suggestion')).toBeNull();
    pickMonth('2026-12');
    http.expectOne(`${api}/schedules/2026-12`).flush(schedule());
    await settle();
    expect(el().querySelector('.suggestion')).toBeNull();
    expect(button('Plan vorschlagen')).toBeTruthy();

    isPdl.set(false);
    fixture.detectChanges();
    expect(button('Plan vorschlagen')).toBeUndefined();
  });

  // --- variants, Übernehmen, download (M6 step 2, M7)

  const acceptUrl = `${api}/schedules/2026-12/suggestion/accept`;
  const exportUrl = `${api}/schedules/2026-12/export`;
  function threeVariants() {
    const v = (variant: number, code: string, hard: number) => ({
      variant,
      suggestionId: `sug${variant}`,
      score: { hard, ask: 0, soft: variant },
      generated: [generated({ code })],
      openSlots: [],
      ruleCheck: { hardCount: 0, softCount: 0, violations: [] },
    });
    return suggestion({ variants: [v(1, 'S1', 0), v(2, 'F6', 0), v(3, 'N', 1)] });
  }

  it('shows the variants as tabs; each one tinted on the plan with its own score', async () => {
    await load();
    button('Plan vorschlagen')!.click();
    http.expectOne({ method: 'POST', url: generateUrl('2026-12') }).flush(jobDone(threeVariants()));
    await settle();
    const tabs = [...el().querySelectorAll<HTMLButtonElement>('.variants button')];
    expect(tabs.map((b) => b.textContent?.trim())).toEqual([
      'Vorschlag 1',
      'Vorschlag 2',
      'Vorschlag 3',
    ]);
    expect(tabs[0].getAttribute('aria-pressed')).toBe('true');
    expect(td(0, 2).textContent).toContain('S1');
    expect(el().querySelector('.sug-score')?.textContent).toBe('keine harten Verstöße · 1 weicher');

    tabs[2].click();
    fixture.detectChanges();
    expect(td(0, 2).textContent).toContain('N');
    expect(el().querySelector('.sug-score')?.textContent).toBe('1 harter Verstoß · 3 weiche');
    expect(tabs[2].getAttribute('aria-pressed')).toBe('true');
  });

  it('"Übernehmen" sends the variant shown, reloads the plan and says how many shifts were entered', async () => {
    await load();
    button('Plan vorschlagen')!.click();
    http.expectOne({ method: 'POST', url: generateUrl('2026-12') }).flush(jobDone(threeVariants()));
    await settle();
    el().querySelectorAll<HTMLButtonElement>('.variants button')[1].click();
    fixture.detectChanges();
    button('Übernehmen')!.click();
    fixture.detectChanges();
    expect(button('Übernimmt …')?.disabled).toBe(true);
    const req = http.expectOne((r) => r.method === 'POST' && r.url === acceptUrl);
    expect(req.request.params.get('variant')).toBe('2');
    req.flush({ month: '2026-12', variant: 2, accepted: 5 });
    await settle();
    http.expectOne(`${api}/schedules`).flush(months);
    http.expectOne(`${api}/schedules/2026-12`).flush(
      schedule({
        people: [
          schedulePerson({ entries: [entry({ date: '2026-12-03', code: 'F6', locked: false })] }),
        ],
      }),
    );
    await settle();
    expect(el().querySelector('.suggestion')).toBeNull();
    expect(el().querySelector('.toast')?.textContent).toBe(
      'Vorschlag 2 übernommen: 5 Schichten eingetragen',
    );
    expect(td(0, 2).textContent).toContain('F6');
    expect(el().querySelector('button.sel-btn')).toBeTruthy(); // editable again
  });

  it('a plan changed after the suggestion (409) keeps the suggestion and shows why', async () => {
    await load();
    button('Plan vorschlagen')!.click();
    http.expectOne({ method: 'POST', url: generateUrl('2026-12') }).flush(jobDone(suggestion()));
    await settle();
    button('Übernehmen')!.click();
    http
      .expectOne((r) => r.url === acceptUrl)
      .flush({ detail: 'Testtext geändert' }, { status: 409, statusText: 'Conflict' });
    await settle();
    expect(el().querySelector('.suggestion .check-error')?.textContent).toContain(
      'Nicht übernommen: Testtext geändert',
    );
    expect(td(0, 2).classList).toContain('suggested');
  });

  describe('download', () => {
    let saved: { name: string; href: string }[];
    beforeEach(() => {
      saved = [];
      URL.createObjectURL = vi.fn(() => 'blob:test');
      URL.revokeObjectURL = vi.fn();
      vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(function (
        this: HTMLAnchorElement,
      ) {
        saved.push({ name: this.download, href: this.href });
      });
    });
    afterEach(() => vi.restoreAllMocks());

    it('downloads the plan as Excel and PDF with the backend file name', async () => {
      await load();
      button('Excel')!.click();
      fixture.detectChanges();
      expect(button('Lädt …')?.disabled).toBe(true);
      const req = http.expectOne((r) => r.url === exportUrl);
      expect(req.request.params.get('format')).toBe('xlsx');
      expect(req.request.params.has('variant')).toBe(false);
      expect(req.request.responseType).toBe('blob');
      req.flush(new Blob(['x']));
      await settle();
      button('PDF')!.click();
      http
        .expectOne((r) => r.url === exportUrl && r.params.get('format') === 'pdf')
        .flush(new Blob(['x']));
      await settle();
      expect(saved).toEqual([
        { name: 'Dienstplan-2026-12.xlsx', href: 'blob:test' },
        { name: 'Dienstplan-2026-12.pdf', href: 'blob:test' },
      ]);
    });

    it('downloads the variant shown; a refusal shows the German text from the file answer', async () => {
      await load();
      button('Plan vorschlagen')!.click();
      http
        .expectOne({ method: 'POST', url: generateUrl('2026-12') })
        .flush(jobDone(threeVariants()));
      await settle();
      el().querySelectorAll<HTMLButtonElement>('.variants button')[2].click();
      fixture.detectChanges();
      button('PDF')!.click();
      const req = http.expectOne((r) => r.url === exportUrl);
      expect(req.request.params.get('variant')).toBe('3');
      req.flush(new Blob(['x']));
      await settle();
      expect(saved.map((f) => f.name)).toEqual(['Dienstplan-2026-12-Vorschlag-3.pdf']);

      button('Excel')!.click();
      http
        .expectOne((r) => r.url === exportUrl)
        .flush(new Blob([JSON.stringify({ detail: 'Testtext kein Vorschlag' })]), {
          status: 404,
          statusText: 'Not Found',
        });
      await settle();
      await settle();
      expect(el().querySelector('.check-error')?.textContent).toContain(
        'Kein Download: Testtext kein Vorschlag',
      );
    });

    it('exports only the station picked in the filter, named on the button and in the file', async () => {
      await load();
      [...el().querySelectorAll<HTMLButtonElement>('.chips button')]
        .find((b) => b.textContent?.trim() === 'NB')!
        .click();
      fixture.detectChanges();
      expect(button('Excel')).toBeUndefined();
      button('PDF NB')!.click();
      const req = http.expectOne((r) => r.url === exportUrl);
      expect(req.request.params.get('station')).toBe('b2');
      req.flush(new Blob(['x']));
      await settle();
      expect(saved.map((f) => f.name)).toEqual(['Dienstplan-2026-12-NB.pdf']);

      button('Alle')!.click();
      fixture.detectChanges();
      button('Excel')!.click();
      const all = http.expectOne((r) => r.url === exportUrl);
      expect(all.request.params.has('station')).toBe(false);
      all.flush(new Blob(['x']));
      await settle();
    });

    it('offers no download for a month without a plan', async () => {
      await load();
      pickMonth('2028-02');
      http.expectOne((r) => r.url === `${api}/employees`).flush(PEOPLE);
      await settle();
      expect(button('Excel')).toBeUndefined();
    });
  });

  // --- station column (home station)

  const stationBtn = (row: number) =>
    el()
      .querySelectorAll('app-month-grid tbody tr')
      [row].querySelector<HTMLButtonElement>('button.station-btn')!;
  function pickStation(row: number, label: string) {
    stationBtn(row).click();
    fixture.detectChanges();
    [...el().querySelectorAll<HTMLButtonElement>('.station-pop button')]
      .find((b) => b.textContent?.replace(/\s+/g, ' ').trim().startsWith(label))!
      .click();
    fixture.detectChanges();
  }

  it('sets a home station right in the plan (PUT home-station) and shows it in the row', async () => {
    await load();
    expect(stationBtn(1).textContent?.trim()).toBe('NB');
    pickStation(1, 'AB');
    const req = http.expectOne({ method: 'PUT', url: `${api}/employees/e2/home-station` });
    expect(req.request.body).toEqual({ buildingId: 'b1' });
    req.flush(employee({ id: 'e2', name: 'Beispiel, Ben', homeBuildingId: 'b1' }));
    await settle();
    expect(stationBtn(1).textContent?.trim()).toBe('AB');
    expect(el().querySelector('.toast')?.textContent).toContain('Beispiel, Ben: Stammstation AB');

    pickStation(0, 'Keine Stammstation');
    http
      .expectOne({ method: 'PUT', url: `${api}/employees/e1/home-station` })
      .flush(employee({ id: 'e1', homeBuildingId: null }));
    await settle();
    expect(stationBtn(0).textContent?.trim()).toBe('–');
    expect(el().querySelector('.toast')?.textContent).toContain('Muster, Anna: keine Stammstation');
  });

  it('shows a refusal and keeps the station', async () => {
    await load();
    pickStation(0, 'NB');
    http.expectOne({ method: 'PUT', url: `${api}/employees/e1/home-station` }).flush(
      {
        detail: 'Testtext Station',
        errors: [{ field: 'buildingId', message: 'Testtext Station' }],
      },
      { status: 400, statusText: 'Bad Request' },
    );
    await settle();
    expect(el().querySelector('.check-error')?.textContent).toContain(
      'Stammstation von Muster, Anna nicht gespeichert',
    );
    expect(stationBtn(0).textContent?.trim()).toBe('AB');
  });

  it('sets a home station in a month without a plan too', async () => {
    await load();
    pickMonth('2028-02');
    http
      .expectOne((r) => r.url === `${api}/employees`)
      .flush([employee({ id: 'e1', homeBuildingId: null })]);
    await settle();
    expect(stationBtn(0).textContent?.trim()).toBe('–');
    pickStation(0, 'NB');
    http
      .expectOne({ method: 'PUT', url: `${api}/employees/e1/home-station` })
      .flush(employee({ id: 'e1', homeBuildingId: 'b2' }));
    await settle();
    expect(stationBtn(0).textContent?.trim()).toBe('NB');
    http.expectNone({ method: 'POST', url: `${api}/schedules` }); // no plan needed for it
  });

  it('shows the counter rows under the people: Fachkräfte + Helfer per day, red under the minimum', async () => {
    await load();
    const req = http.match(countUrl).at(-1)!;
    expect(req.request.method).toBe('POST');
    expect(req.request.body.from).toBe('2026-12-01');
    expect(req.request.body.assignments.length).toBeGreaterThan(0);
    req.flush({
      lines: [
        {
          buildingId: null,
          stationCode: null,
          shift: 'FRUEH',
          minFachkraft: 1,
          minHelfer: 1,
          idealFachkraft: null,
          idealHelfer: null,
        },
      ],
      days: [
        { date: '2026-12-01', counts: [{ fachkraft: 1, helfer: 1, status: 'OK' }] },
        { date: '2026-12-02', counts: [{ fachkraft: 0, helfer: 2, status: 'BELOW_MIN' }] },
      ],
    });
    await settle();
    const row = el().querySelector('tfoot tr.counter')!;
    expect(row.querySelector('th')?.textContent).toContain('Früh alle');
    const cells = [...row.querySelectorAll('td.count')];
    expect(cells[0].textContent?.trim()).toBe('1+1');
    expect(cells[1].classList).toContain('below-min');
    expect(cells[1].getAttribute('title')).toContain('unter dem Minimum');
  });

  it('lets a WBL with "Plan bearbeiten" edit entries, but not ask for suggestions', async () => {
    isPdl.set(false);
    wblMayEdit.set(true);
    await load();
    expect(el().querySelector('button.station-btn')).not.toBeNull();
    expect(button('Plan vorschlagen')).toBeUndefined();
  });

  it('shows the station read-only to the WBL and in a suggestion', async () => {
    isPdl.set(false);
    await load();
    expect(el().querySelector('button.station-btn')).toBeNull();
    expect(el().querySelector('.station-text')?.textContent?.trim()).toBe('AB');
    isPdl.set(true);
    fixture.detectChanges();
    button('Plan vorschlagen')!.click();
    http
      .expectOne({ method: 'POST', url: `${api}/schedules/2026-12/generate-job` })
      .flush(jobDone(suggestion()));
    await settle();
    expect(el().querySelector('button.station-btn')).toBeNull();
  });

  it('looks fine with zero stations: empty station cells, no station chips, a hint where to add them', async () => {
    http.expectOne(`${api}/schedules`).flush(months);
    http.expectOne((r) => r.url === `${api}/buildings`).flush([]);
    await settle();
    http.expectOne(`${api}/schedules/2026-12`).flush(
      schedule({
        people: [
          schedulePerson({ homeStationCode: null, entries: [entry({ stationCode: null })] }),
        ],
      }),
    );
    await settle();
    expect(el().querySelector('.chips')).toBeNull();
    expect(stationBtn(0).textContent?.trim()).toBe('–');
    expect(td(0, 0).textContent?.trim()).toBe('F6');
    stationBtn(0).click();
    fixture.detectChanges();
    expect(el().querySelector('.st-none')?.textContent).toContain('Noch keine Station angelegt.');
  });
});
