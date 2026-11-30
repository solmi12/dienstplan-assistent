import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { CurrentUser } from '../auth/current-user';
import { TEST_BUILDINGS } from '../testing/test-employees';
import { candidate, importedPerson, preview, question } from '../testing/test-import';
import { TEST_SETTINGS, provideTestSettings } from '../testing/test-settings';
import { ImportPage } from './import-page';

describe('ImportPage', () => {
  let fixture: ComponentFixture<ImportPage>;
  let httpMock: HttpTestingController;
  const url = `${TEST_SETTINGS.apiUrl}/imports/preview`;
  const importUrl = `${TEST_SETTINGS.apiUrl}/imports`;
  const buildingsUrl = `${TEST_SETTINGS.apiUrl}/buildings`;
  const el = () => fixture.nativeElement as HTMLElement;
  const isPdl = signal(true);
  const xlsx = (name = 'dienstplan-2026-12.xlsx') => new File(['x'], name);

  beforeEach(async () => {
    isPdl.set(true);
    await TestBed.configureTestingModule({
      imports: [ImportPage],
      providers: [
        provideRouter([]),
        provideHttpClient(),
        provideHttpClientTesting(),
        provideTestSettings(),
        { provide: CurrentUser, useValue: { isPdl, isLoading: signal(false) } },
      ],
    }).compileComponents();
    httpMock = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(ImportPage);
    fixture.detectChanges();
  });

  afterEach(() => httpMock.verify());

  function pick(...files: File[]) {
    const input = el().querySelector('input[type=file]') as HTMLInputElement;
    Object.defineProperty(input, 'files', { value: files, configurable: true });
    input.dispatchEvent(new Event('change'));
    fixture.detectChanges();
  }

  /** Lets the upload promise finish, answers the station list the page loads, then renders. */
  async function settle() {
    await new Promise((resolve) => setTimeout(resolve));
    fixture.detectChanges();
    for (const r of httpMock.match(buildingsUrl)) r.flush(TEST_BUILDINGS);
    await new Promise((resolve) => setTimeout(resolve));
    fixture.detectChanges();
    await fixture.whenStable();
  }

  async function answer(body: object) {
    httpMock.expectOne(url).flush(body);
    await settle();
  }

  it('sends the file as multipart field "file" and shows month, people and plan', async () => {
    pick(xlsx());
    const req = httpMock.expectOne(url);
    expect(req.request.method).toBe('POST');
    const body = req.request.body as FormData;
    expect((body.get('file') as File).name).toBe('dienstplan-2026-12.xlsx');
    expect(body.has('month')).toBe(false);
    expect(el().textContent).toContain('wird gelesen');

    req.flush(
      preview({
        holidays: ['2026-12-25'],
        people: [
          importedPerson({}),
          importedPerson({
            row: 9,
            name: 'Beispiel, Ben',
            match: 'NEW',
            employeeId: null,
            contract: null,
            contractText: null,
          }),
        ],
      }),
    );
    await settle();

    expect(el().querySelector('.facts')?.textContent).toContain('Dezember 2026');
    expect(el().querySelector('.facts')?.textContent).toContain('1 bekannt · 0 ähnlich · 1 neu');
    expect(el().querySelector('.verdict.ok')).not.toBeNull();
    const rows = [...el().querySelectorAll('.plan tbody tr')];
    expect(rows.length).toBe(2);
    expect(rows[0].textContent).toContain('38,50 Std./Woche');
    expect(rows[0].textContent).toContain('F6');
    expect(rows[0].textContent).toContain('AB');
    expect(rows[0].textContent).toContain('-6,50');
    expect(rows[1].querySelector('.match')?.textContent).toBe('neu');
  });

  it('shows errors and questions, and marks the cells of a question in the plan', async () => {
    pick(xlsx());
    await answer(
      preview({
        canImport: false,
        problems: [
          { level: 'WARNING', cell: 'B13', message: 'Zeile ohne Namen übersprungen' },
          { level: 'ERROR', cell: null, message: 'Kein Monat gefunden' },
        ],
        questions: [
          question({
            id: 'code:F9',
            type: 'UNKNOWN_CODE',
            text: 'Code F9 ist unbekannt.',
            code: 'F9',
            cells: ['C6'],
          }),
          question({
            id: 'person:6',
            type: 'SIMILAR_PERSON',
            text: 'Ist „Muster, Anna“ eine dieser Personen?',
            candidates: [candidate({ active: false })],
          }),
        ],
      }),
    );

    expect(el().querySelector('.verdict.bad')).not.toBeNull();
    const problems = [...el().querySelectorAll('.problem')].map((p) => p.textContent);
    expect(problems[0]).toContain('Kein Monat gefunden'); // errors first
    expect(problems[1]).toContain('B13');
    expect([...el().querySelectorAll('.block h3')].map((h) => h.textContent)).toEqual([
      'Personen',
      'Schichtcodes und Stationen',
    ]);
    expect(el().querySelector('[data-type=SIMILAR_PERSON]')?.textContent).toContain('Muster, Anne');
    expect(el().querySelector('[data-type=SIMILAR_PERSON]')?.textContent).toContain('inaktiv');
    const flagged = el().querySelector('.plan td.flag') as HTMLElement;
    expect(flagged.textContent).toContain('F6');
    expect(flagged.title).toBe('Code F9 ist unbekannt.');
  });

  it('sends the same file again with the month the PDL chose', async () => {
    pick(xlsx('plan.xlsx'));
    await answer(
      preview({
        month: null,
        questions: [question({ id: 'month', type: 'MONTH_MISSING', text: 'Welcher Monat?' })],
      }),
    );
    expect(el().querySelector('.facts')?.textContent).toContain('fehlt');

    const monthInput = el().querySelector('input[type=month]') as HTMLInputElement;
    monthInput.value = '2026-12';
    monthInput.dispatchEvent(new Event('input'));
    fixture.detectChanges();
    (el().querySelector('.month-answer button') as HTMLButtonElement).click();

    const req = httpMock.expectOne(url);
    const body = req.request.body as FormData;
    expect((body.get('file') as File).name).toBe('plan.xlsx');
    expect(body.get('month')).toBe('2026-12');
    req.flush(preview({}));
    await settle();
    expect(el().querySelector('.facts')?.textContent).toContain('Dezember 2026');
  });

  it('shows the German text of a refused upload and keeps the upload box', async () => {
    pick(xlsx());
    httpMock
      .expectOne(url)
      .flush(
        { detail: 'Die Datei ist zu groß (höchstens 10 MB)' },
        { status: 413, statusText: 'Too Large' },
      );
    await settle();
    expect(el().querySelector('.alert')?.textContent).toContain('zu groß');
    expect(el().querySelector('.drop')).not.toBeNull();
  });

  it('refuses other files than .xlsx without asking the server', () => {
    pick(xlsx('plan.pdf'));
    httpMock.expectNone(url);
    expect(el().querySelector('.alert')?.textContent).toContain('.xlsx');
  });

  it('tells a WBL that only the PDL imports', () => {
    isPdl.set(false);
    fixture.detectChanges();
    expect(el().textContent).toContain('Keine Berechtigung');
    expect(el().querySelector('input[type=file]')).toBeNull();
  });

  describe('answering and importing', () => {
    const questions = [
      question({ id: 'person:6', type: 'NEW_PERSON', text: 'Muster, Anna ist neu.', row: 6 }),
      question({ id: 'person:9', type: 'NEW_PERSON', text: 'Beispiel, Ben ist neu.', row: 9 }),
      question({
        id: 'code:F9',
        type: 'UNKNOWN_CODE',
        text: 'Code F9 ist unbekannt.',
        code: 'F9',
        cells: ['C6'],
      }),
    ];
    const cards = () => [...el().querySelectorAll('.question')] as HTMLElement[];
    const importButton = () =>
      [...el().querySelectorAll('.send button')].find((b) =>
        b.textContent?.includes('Importieren'),
      ) as HTMLButtonElement;

    function choose(card: HTMLElement, label: string) {
      const option = [...card.querySelectorAll('.option')].find((o) =>
        o.textContent?.includes(label),
      )!;
      (option.querySelector('input') as HTMLInputElement).click();
      fixture.detectChanges();
    }

    async function load() {
      pick(xlsx());
      await answer(
        preview({
          questions,
          people: [importedPerson({}), importedPerson({ row: 9, name: 'Beispiel, Ben' })],
        }),
      );
    }

    function answerAll() {
      (el().querySelector('.group-head button') as HTMLButtonElement).click(); // "Alle 2 neuen Personen anlegen"
      fixture.detectChanges();
      const select = cards()[0].querySelector('select') as HTMLSelectElement; // Gruppe
      select.value = 'FACHKRAFT';
      select.dispatchEvent(new Event('change'));
      fixture.detectChanges();
      choose(cards()[2], 'Diese Zellen auslassen');
    }

    it('shows what is still open only after the first try, and sends nothing then', async () => {
      await load();
      expect(el().querySelector('.send')?.textContent).toContain('0 von 3');
      expect(el().querySelector('.question .error')).toBeNull();
      importButton().click();
      await settle();
      httpMock.expectNone(importUrl);
      expect(el().querySelectorAll('.question.invalid').length).toBe(3);
      expect(el().querySelector('.send-error')?.textContent).toContain('3 markierten');
    });

    it('sends the file and one answer per question, then shows the result and the rule check', async () => {
      await load();
      answerAll();
      expect(el().querySelector('.send')?.textContent).toContain('3 von 3');
      importButton().click();
      const req = httpMock.expectOne(importUrl);
      const body = req.request.body as FormData;
      expect((body.get('file') as File).name).toBe('dienstplan-2026-12.xlsx');
      const part = body.get('answers') as Blob;
      expect(part.type).toBe('application/json');
      expect(JSON.parse(await part.text())).toEqual({
        answers: [
          { questionId: 'person:6', action: 'CREATE', group: 'FACHKRAFT', homeStationCode: null },
          { questionId: 'person:9', action: 'CREATE', group: null, homeStationCode: null },
          { questionId: 'code:F9', action: 'SKIP' },
        ],
      });
      req.flush({
        scheduleId: 's1',
        month: '2026-12',
        created: {
          employees: [
            { id: 'e6', name: 'Muster, Anna' },
            { id: 'e9', name: 'Beispiel, Ben' },
          ],
          stations: [],
          codes: [],
        },
        skipped: { people: [], cells: [{ cell: 'C6', code: 'F9', name: 'Muster, Anna' }] },
        preferenceSuggestions: [
          {
            employeeId: 'e6',
            name: 'Muster, Anna',
            type: 'ONLY',
            shifts: ['SPAET'],
            percent: 92,
            shiftCount: 25,
          },
          {
            employeeId: 'e9',
            name: 'Beispiel, Ben',
            type: 'LIKES',
            shifts: ['FRUEH'],
            percent: 74,
            shiftCount: 19,
          },
        ],
        ruleCheck: {
          hardCount: 1,
          softCount: 0,
          violations: [
            {
              rule: 'GROUP_MISSING',
              strength: 'HARD',
              date: '2026-12-01',
              employeeId: 'e9',
              buildingId: null,
              message: 'Gruppe fehlt – bitte festlegen',
              hint: null,
            },
          ],
        },
      });
      await settle();
      const result = el().querySelector('app-import-result')!;
      expect(result.textContent).toContain('Dezember 2026 ist importiert.');
      const suggestions = [...result.querySelectorAll('.suggestions li')].map(
        (li) => li.textContent,
      );
      expect(suggestions[0]).toContain('kann nur Spät?');
      expect(suggestions[0]).toContain('(92 % von 25 Diensten)');
      expect(suggestions[1]).toContain('lieber Früh?');
      expect(result.textContent).toContain('C6');
      const rule = result.querySelector('app-violation-list .rule')!;
      expect(rule.textContent).toContain('Gruppe fehlt');
      expect(rule.textContent).toContain('Beispiel, Ben'); // name of a created person
      expect(rule.querySelector('a.fix')?.getAttribute('href')).toBe('/mitarbeitende?person=e9');
      expect(el().querySelector('.questions')).toBeNull();
    });

    it('shows the backend’s field messages at the question', async () => {
      await load();
      answerAll();
      importButton().click();
      httpMock.expectOne(importUrl).flush(
        {
          detail: 'Bitte prüfen',
          errors: [{ field: 'person:9.group', message: 'Gruppe passt nicht' }],
        },
        { status: 400, statusText: 'Bad Request' },
      );
      await settle();
      expect(cards()[1].textContent).toContain('Gruppe passt nicht');
      expect(el().querySelector('.send-error')?.textContent).toContain('markierten Antworten');
    });

    it('offers to load the preview again after a 409 and keeps the answers', async () => {
      await load();
      answerAll();
      importButton().click();
      httpMock.expectOne(importUrl).flush(
        {
          detail:
            'Die Datei oder die Daten haben sich seit der Vorschau geändert. Bitte Vorschau neu laden.',
        },
        { status: 409, statusText: 'Conflict' },
      );
      await settle();
      expect(el().querySelector('.send-error')?.textContent).toContain(
        'seit der Vorschau geändert',
      );
      const reload = [...el().querySelectorAll('.send button')].find((b) =>
        b.textContent?.includes('Vorschau neu laden'),
      ) as HTMLButtonElement;
      reload.click();
      await answer(preview({ questions }));
      expect(el().querySelector('.send')?.textContent).toContain('3 von 3');
      expect(el().querySelector('.send-error')).toBeNull();
    });

    it('cannot import while the month is missing or the file has errors', async () => {
      pick(xlsx());
      await answer(
        preview({ month: null, questions: [question({ id: 'month', type: 'MONTH_MISSING' })] }),
      );
      expect(importButton().disabled).toBe(true);
      expect(el().querySelector('.send')?.textContent).toContain('Monat wählen');
      (el().querySelector('.summary .btn') as HTMLButtonElement).click(); // "Andere Datei"
      fixture.detectChanges();
      pick(xlsx());
      await answer(
        preview({
          canImport: false,
          problems: [{ level: 'ERROR', cell: null, message: 'Aufbau der Datei nicht erkannt' }],
          people: [],
        }),
      );
      expect(el().querySelector('.send')).toBeNull();
    });
  });

  describe('several files', () => {
    const done = (month: string) => ({
      scheduleId: 's-' + month,
      month,
      created: { employees: [{ id: 'e6', name: 'Muster, Anna' }], stations: [], codes: [] },
      skipped: { people: [], cells: [] },
      ruleCheck: { hardCount: 2, softCount: 1, violations: [] },
    });
    const button = (text: string) =>
      [...el().querySelectorAll('button')].find((b) =>
        b.textContent?.includes(text),
      ) as HTMLButtonElement;
    const files = () => [...el().querySelectorAll('.files li')].map((li) => li.textContent);
    const importButton = () =>
      [...el().querySelectorAll('.send button')].find((b) =>
        b.textContent?.includes('Importieren'),
      ) as HTMLButtonElement;

    async function firstReads() {
      pick(xlsx('nov.xlsx'), xlsx('okt.xlsx'), xlsx('ohne-monat.xlsx'), xlsx('kaputt.xlsx'));
      await answer(preview({ month: '2026-11' }));
      await answer(preview({ month: '2026-10' }));
      await answer(
        preview({ month: null, questions: [question({ id: 'month', type: 'MONTH_MISSING' })] }),
      );
      await answer(
        preview({
          canImport: false,
          people: [],
          problems: [{ level: 'ERROR', cell: null, message: 'Aufbau der Datei nicht erkannt' }],
        }),
      );
    }

    it('reads each file once, sorts by month and asks for a missing month', async () => {
      await firstReads();
      const list = files();
      expect(list[0]).toContain('okt.xlsx');
      expect(list[0]).toContain('Oktober 2026');
      expect(list[1]).toContain('November 2026');
      expect(list[2]).toContain('Monat (fehlt in der Datei)');
      expect(list[3]).toContain('Aufbau der Datei nicht erkannt');
      expect(button('Import starten').disabled).toBe(true);
      expect(el().textContent).toContain('Bei einer Datei fehlt der Monat.');

      const month = el().querySelector('.files input[type=month]') as HTMLInputElement;
      month.value = '2026-12';
      month.dispatchEvent(new Event('input'));
      fixture.detectChanges();
      expect(button('Import starten').disabled).toBe(false);
      expect(button('Import starten').textContent).toContain('3 Dateien');
    });

    it('runs the files oldest first, each with a fresh preview, and sums up at the end', async () => {
      await firstReads();
      const month = el().querySelector('.files input[type=month]') as HTMLInputElement;
      month.value = '2026-12';
      month.dispatchEvent(new Event('input'));
      fixture.detectChanges();
      button('Import starten').click();
      fixture.detectChanges();

      // 1: Oktober, read again now
      let req = httpMock.expectOne(url);
      expect((req.request.body as FormData).get('file')).toHaveProperty('name', 'okt.xlsx');
      req.flush(preview({ month: '2026-10' }));
      await settle();
      expect(el().querySelector('app-import-run-bar')?.textContent).toContain(
        'Datei 1 von 3: Oktober 2026',
      );
      importButton().click();
      httpMock.expectOne(importUrl).flush(done('2026-10'));
      await settle();
      expect(el().querySelector('app-import-result')?.textContent).toContain(
        'Oktober 2026 ist importiert.',
      );
      button('Weiter').click();
      fixture.detectChanges();

      // 2: November, skipped
      req = httpMock.expectOne(url);
      expect((req.request.body as FormData).get('file')).toHaveProperty('name', 'nov.xlsx');
      req.flush(preview({ month: '2026-11' }));
      await settle();
      expect(el().querySelector('app-import-run-bar')?.textContent).toContain('Datei 2 von 3');
      button('Datei überspringen').click();
      fixture.detectChanges();

      // 3: the file without a month, sent with the PDL's month
      req = httpMock.expectOne(url);
      expect((req.request.body as FormData).get('month')).toBe('2026-12');
      req.flush(preview({ month: '2026-12' }));
      await settle();
      importButton().click();
      const imp = httpMock.expectOne(importUrl);
      expect((imp.request.body as FormData).get('month')).toBe('2026-12');
      imp.flush(done('2026-12'));
      await settle();
      button('Weiter').click();
      fixture.detectChanges();

      const summary = el().querySelector('app-import-queue-view')!;
      expect(summary.textContent).toContain('2 von 4 Dateien importiert');
      expect(summary.textContent).toContain('Zusammen 2 neue Personen · 4 harte und 2 weiche');
      const rows = [...summary.querySelectorAll('tbody tr')].map((r) => r.textContent);
      expect(rows[0]).toContain('importiert');
      expect(rows[1]).toContain('übersprungen');
      expect(rows[3]).toContain('nicht importierbar');
    });

    it('stops on "Import abbrechen" and keeps what was imported', async () => {
      await firstReads();
      (el().querySelector('.files li:nth-child(3) button') as HTMLButtonElement).click(); // remove the file without month
      fixture.detectChanges();
      button('Import starten').click();
      fixture.detectChanges();
      httpMock.expectOne(url).flush(preview({ month: '2026-10' }));
      await settle();
      button('Import abbrechen').click();
      fixture.detectChanges();
      const rows = [...el().querySelectorAll('app-import-queue-view tbody tr')].map(
        (r) => r.textContent,
      );
      expect(rows.length).toBe(3);
      expect(rows[0]).toContain('abgebrochen');
      expect(rows[1]).toContain('abgebrochen');
    });

    it('keeps the single-file import when only one file is chosen', async () => {
      pick(xlsx());
      await answer(preview({}));
      expect(el().querySelector('app-import-queue-view')).toBeNull();
      expect(el().querySelector('app-import-run-bar')).toBeNull();
      expect(el().textContent).toContain('Andere Datei');
    });
  });

  describe('entries the PDL made in the app (ENTRY_CONFLICT)', () => {
    const similar = question({
      id: 'person:9',
      type: 'SIMILAR_PERSON',
      row: 9,
      name: 'Muster, Ana',
      text: 'Muster, Ana: ähnlich wie Muster, Anna oder Muster, Anja.',
      candidates: [
        candidate({ employeeId: 'e1', name: 'Muster, Anna' }),
        candidate({ employeeId: 'e2', name: 'Muster, Anja' }),
      ],
    });
    const conflict = (employeeId: string, name: string, date: string, cell: string) =>
      question({
        id: `entry:9:${date}:${employeeId}`,
        type: 'ENTRY_CONFLICT',
        row: 9,
        name: 'Muster, Ana',
        text: `${name} am ${date}: in der App UR (Urlaub), in der Datei F6. Was soll gelten?`,
        code: 'F6',
        cells: [cell],
        conflict: {
          employeeId,
          employeeName: name,
          date,
          appCode: 'UR',
          appLabel: 'Urlaub',
          fileCode: 'F6',
          recommended: 'KEEP_APP',
        },
      });
    const questions = [
      similar,
      conflict('e1', 'Muster, Anna', '2026-12-03', 'E9'),
      conflict('e1', 'Muster, Anna', '2026-12-04', 'F9'),
      conflict('e2', 'Muster, Anja', '2026-12-05', 'G9'),
    ];
    const cards = () => [...el().querySelectorAll('.question')] as HTMLElement[];
    const option = (card: HTMLElement, label: string) =>
      [...card.querySelectorAll('.option')]
        .find((o) => o.textContent?.includes(label))!
        .querySelector('input') as HTMLInputElement;

    it('shows the conflicts of the matched candidate only, keeps the app entry by default, reports what stayed', async () => {
      pick(xlsx());
      await answer(
        preview({
          questions,
          people: [
            importedPerson({ row: 9, name: 'Muster, Ana', match: 'SIMILAR', employeeId: null }),
          ],
        }),
      );
      expect(cards()).toHaveLength(1); // who the person is comes first
      expect(el().textContent).not.toContain('Einträge in der App');

      option(cards()[0], 'Ist diese Person').click();
      fixture.detectChanges();
      option(cards()[0], 'Muster, Anna').click();
      fixture.detectChanges();
      expect(el().textContent).toContain('Einträge in der App');
      expect(cards().map((c) => c.dataset['type'])).toEqual([
        'SIMILAR_PERSON',
        'ENTRY_CONFLICT',
        'ENTRY_CONFLICT',
      ]);
      expect(option(cards()[1], 'UR (Urlaub) behalten').checked).toBe(true);
      expect(el().querySelector('.send')?.textContent).toContain('3 von 3');
      option(cards()[2], 'F6 aus der Datei').click(); // 4.12.: the file wins
      fixture.detectChanges();

      const importButton = [...el().querySelectorAll('.send button')].find((b) =>
        b.textContent?.includes('Importieren'),
      ) as HTMLButtonElement;
      importButton.click();
      const req = httpMock.expectOne(importUrl);
      const part = (req.request.body as FormData).get('answers') as Blob;
      expect(JSON.parse(await part.text())).toEqual({
        answers: [
          { questionId: 'person:9', action: 'MATCH', employeeId: 'e1' },
          { questionId: 'entry:9:2026-12-03:e1', action: 'KEEP_APP' },
          { questionId: 'entry:9:2026-12-04:e1', action: 'TAKE_FILE' },
        ],
      });
      req.flush({
        scheduleId: 's1',
        month: '2026-12',
        created: { employees: [], stations: [], codes: [] },
        skipped: { people: [], cells: [] },
        keptAppEntries: [
          { cell: 'E9', name: 'Muster, Ana', date: '2026-12-03', appCode: 'UR', fileCode: 'F6' },
        ],
        preferenceSuggestions: [],
        ruleCheck: { hardCount: 0, softCount: 0, violations: [] },
      });
      await settle();
      const kept = el().querySelector('app-import-result .kept')!;
      expect(kept.textContent?.replace(/\s+/g, ' ').trim()).toBe(
        'E9 Muster, Ana, 03.12.: UR statt F6',
      );
    });

    it("sets all of a person's conflicts at once; single days can still be changed", async () => {
      pick(xlsx());
      await answer(
        preview({
          questions,
          people: [
            importedPerson({ row: 9, name: 'Muster, Ana', match: 'SIMILAR', employeeId: null }),
          ],
        }),
      );
      option(cards()[0], 'Ist diese Person').click();
      fixture.detectChanges();
      option(cards()[0], 'Muster, Anna').click();
      fixture.detectChanges();
      const head = el().querySelector('.person-head')!;
      expect(head.querySelector('h4')?.textContent?.trim()).toBe('Muster, Anna: 2 Tage');
      const all = (label: string) =>
        [...head.querySelectorAll<HTMLButtonElement>('button')].find(
          (b) => b.textContent?.trim() === label,
        )!;
      expect(all('Alle App-Einträge behalten').getAttribute('aria-pressed')).toBe('true'); // preselected
      all('Alle aus der Datei übernehmen').click();
      fixture.detectChanges();
      expect(option(cards()[1], 'F6 aus der Datei').checked).toBe(true);
      expect(option(cards()[2], 'F6 aus der Datei').checked).toBe(true);
      expect(all('Alle aus der Datei übernehmen').getAttribute('aria-pressed')).toBe('true');
      option(cards()[1], 'UR (Urlaub) behalten').click(); // one day back
      fixture.detectChanges();
      expect(option(cards()[1], 'UR (Urlaub) behalten').checked).toBe(true);
      expect(option(cards()[2], 'F6 aus der Datei').checked).toBe(true);
      expect(all('Alle aus der Datei übernehmen').getAttribute('aria-pressed')).toBe('false');
      expect(all('Alle App-Einträge behalten').getAttribute('aria-pressed')).toBe('false');

      // the other candidate has a single conflict: no shortcut there
      option(cards()[0], 'Muster, Anja').click();
      fixture.detectChanges();
      expect(el().querySelector('.person-head h4')?.textContent?.trim()).toBe('Muster, Anja: 1 Tag');
      expect(el().querySelector('.person-head .all')).toBeNull();
    });

    it('asks no conflict when the person is skipped', async () => {
      pick(xlsx());
      await answer(
        preview({
          questions,
          people: [
            importedPerson({ row: 9, name: 'Muster, Ana', match: 'SIMILAR', employeeId: null }),
          ],
        }),
      );
      option(cards()[0], 'Nicht übernehmen').click();
      fixture.detectChanges();
      expect(cards()).toHaveLength(1);
      expect(el().querySelector('.send')?.textContent).toContain('1 von 1');
    });
  });
});
