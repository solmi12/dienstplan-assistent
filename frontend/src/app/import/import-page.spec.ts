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

  function pick(file: File) {
    const input = el().querySelector('input[type=file]') as HTMLInputElement;
    Object.defineProperty(input, 'files', { value: [file], configurable: true });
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
});
