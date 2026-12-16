import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { CurrentUser } from '../auth/current-user';
import { TEST_BUILDINGS } from '../testing/test-employees';
import { candidate, importedPerson, preview, question } from '../testing/test-import';
import { TEST_SETTINGS, provideTestSettings } from '../testing/test-settings';
import { shiftCode } from '../testing/test-shift-codes';
import { ImportPage } from './import-page';

describe('ImportPage', () => {
  let fixture: ComponentFixture<ImportPage>;
  let httpMock: HttpTestingController;
  const url = `${TEST_SETTINGS.apiUrl}/imports/preview`;
  const importUrl = `${TEST_SETTINGS.apiUrl}/imports`;
  const buildingsUrl = `${TEST_SETTINGS.apiUrl}/buildings`;
  const codesUrl = `${TEST_SETTINGS.apiUrl}/shift-codes`;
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

  afterEach(() => {
    // the saved layouts list on the upload screen (own spec: import-layouts.spec.ts)
    for (const r of httpMock.match(`${TEST_SETTINGS.apiUrl}/import-layouts`))
      if (!r.cancelled) r.flush([]);
    httpMock.verify();
  });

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
    // saved layouts list, shown again with the upload box
    for (const r of httpMock.match(`${TEST_SETTINGS.apiUrl}/import-layouts`))
      if (!r.cancelled) r.flush([]);
    // the legend of the month, loaded only for unknown codes and colours ("Vorhandenen Code verwenden")
    for (const r of httpMock.match((q) => q.url === codesUrl)) {
      r.flush([
        shiftCode({}),
        shiftCode({ id: 'ur', code: 'UR', label: 'Urlaub', category: 'ABWESEND' }),
      ]);
    }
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

  it('refuses other files than Excel, PDF or photos without asking the server', () => {
    pick(xlsx('plan.txt'));
    httpMock.expectNone(url);
    expect(el().querySelector('.alert')?.textContent).toContain('.xlsx oder .xls), PDF oder Fotos');
  });

  describe('photos / PDF of one plan', () => {
    const photo = (name: string, type = 'image/jpeg') => new File(['x'], name, { type });
    const buttonWith = (text: string) =>
      [...el().querySelectorAll('button')].find((b) => b.textContent?.includes(text)) as
        HTMLButtonElement | undefined;

    it('collects the pictures first, reads them together, then uses the readingId only', async () => {
      pick(photo('seite1.jpg'), photo('seite2.pdf', 'application/pdf'));
      await settle();
      httpMock.expectNone(url); // nothing sent before "Plan lesen"
      const names = [...el().querySelectorAll('.pictures li .file-name')].map((n) => n.textContent);
      expect(names).toEqual(['seite1.jpg', 'seite2.pdf']);
      expect(el().querySelector('.pictures input[capture=environment]')).not.toBeNull();

      pick(photo('seite3.png', 'image/png')); // more can be added
      await settle();
      buttonWith('Entfernen')!.click(); // seite1 out again
      fixture.detectChanges();
      buttonWith('Plan lesen (2 Bilder)')!.click();
      fixture.detectChanges();
      expect(el().textContent).toContain('„2 Bilder“ wird gelesen');
      expect(el().textContent).toContain('Die KI liest den Plan');

      const first = httpMock.expectOne(url);
      const sent = first.request.body as FormData;
      expect(sent.getAll('file').map((f) => (f as File).name)).toEqual([
        'seite2.pdf',
        'seite3.png',
      ]);
      first.flush(
        preview({
          month: null,
          readingId: 'r1',
          questions: [question({ id: 'month', type: 'MONTH_MISSING', text: 'Welcher Monat?' })],
        }),
      );
      await settle();

      // the month answer: the kept reading, not the pictures again
      const monthInput = el().querySelector('input[type=month]') as HTMLInputElement;
      monthInput.value = '2026-12';
      monthInput.dispatchEvent(new Event('input'));
      fixture.detectChanges();
      (el().querySelector('.month-answer button') as HTMLButtonElement).click();
      const again = httpMock.expectOne(url);
      const body = again.request.body as FormData;
      expect(body.get('readingId')).toBe('r1');
      expect(body.get('month')).toBe('2026-12');
      expect(body.has('file')).toBe(false);
      again.flush(preview({ readingId: 'r1', questions: [] }));
      await settle();
      expect(el().querySelector('.file-name')?.textContent).toBe('2 Bilder');

      buttonWith('Importieren')!.click();
      const imp = httpMock.expectOne(importUrl);
      const importBody = imp.request.body as FormData;
      expect(importBody.get('readingId')).toBe('r1');
      expect(importBody.has('file')).toBe(false);
      expect(importBody.get('month')).toBe('2026-12');
      expect(JSON.parse(await (importBody.get('answers') as Blob).text())).toEqual({ answers: [] });
      imp.flush({ message: 'x' }, { status: 400, statusText: 'Bad Request' });
      await settle();
    });

    describe('new codes from the legend', () => {
      const suggestionsUrl = `${TEST_SETTINGS.apiUrl}/imports/code-suggestions`;
      // invented legend lines (test data only)
      const n9 = {
        code: 'N9',
        name: 'Nacht lang',
        kind: 'WORK' as const,
        category: 'NACHT' as const,
        start: '21:00:00',
        end: '06:30:00',
        hours: '9.00',
        blocksDay: false,
        night: true,
        legendText: 'N9 Nacht lang 21:00-06:30 9,00',
      };
      const kx = {
        ...n9,
        code: 'KX',
        name: 'Testabwesenheit',
        kind: 'ABSENCE' as const,
        category: 'ABWESEND' as const,
        start: null,
        end: null,
        hours: null,
        blocksDay: true,
        night: false,
        legendText: 'KX Testabwesenheit',
      };
      const unknown = (code: string) =>
        question({ id: `code-${code}`, type: 'UNKNOWN_CODE', code, text: `Code ${code} unbekannt` });

      async function read(suggestions: object[]) {
        pick(photo('plan.pdf', 'application/pdf'));
        await settle();
        buttonWith('Plan lesen')!.click();
        httpMock.expectOne(url).flush(
          preview({
            readingId: 'r1',
            questions: [unknown('N9'), unknown('KX')],
            codeSuggestions: suggestions,
          } as object),
        );
        await settle();
      }

      it('shows each suggestion with its legend line; approve sends the decision and shows the new preview', async () => {
        await read([n9, kx]);
        const cards = [...el().querySelectorAll('.suggestion')] as HTMLElement[];
        expect(cards.map((c) => c.dataset['code'])).toEqual(['N9', 'KX']);
        expect(cards[0].textContent).toContain('„N9 Nacht lang 21:00-06:30 9,00“');
        expect(cards[0].textContent).toContain('21:00–06:30');
        expect(cards[0].textContent).toContain('über Nacht');
        expect((cards[0].querySelector('input') as HTMLInputElement).value).toBe('9,00');
        // the kind the backend suggested is the one shown (not the first of the list)
        expect((cards[0].querySelector('select') as HTMLSelectElement).value).toBe('NACHT');
        expect((cards[1].querySelector('select') as HTMLSelectElement).value).toBe('ABWESEND');

        (cards[0].querySelector('.btn.primary') as HTMLButtonElement).click();
        const req = httpMock.expectOne(suggestionsUrl);
        expect(req.request.method).toBe('POST');
        expect(req.request.body).toEqual({
          readingId: 'r1',
          month: undefined,
          decisions: [{ code: 'N9', approve: true }],
        });
        // the backend saved N9 and answers the preview again from the reading: its question is gone
        req.flush(preview({ readingId: 'r1', questions: [unknown('KX')], codeSuggestions: [kx] } as object));
        await settle();
        expect([...el().querySelectorAll('.suggestion')].map((c) => (c as HTMLElement).dataset['code'])).toEqual([
          'KX',
        ]);
        expect(el().textContent).not.toContain('Code N9 unbekannt');
        httpMock.expectNone(url); // no new reading of the pictures
      });

      it('reject sends approve false; the old question stays', async () => {
        await read([kx]);
        (el().querySelector('.suggestion .btn.ghost') as HTMLButtonElement).click();
        const req = httpMock.expectOne(suggestionsUrl);
        expect(req.request.body.decisions).toEqual([{ code: 'KX', approve: false }]);
        req.flush(preview({ readingId: 'r1', questions: [unknown('KX')], codeSuggestions: [] } as object));
        await settle();
        expect(el().querySelector('.suggestion')).toBeNull();
        expect(el().textContent).toContain('Code KX unbekannt');
      });

      it('asks for the kind when the AI gave none, sends the changed hours, shows a server error', async () => {
        await read([{ ...n9, category: null, hours: null }]);
        const card = el().querySelector('.suggestion') as HTMLElement;
        (card.querySelector('.btn.primary') as HTMLButtonElement).click();
        fixture.detectChanges();
        httpMock.expectNone(suggestionsUrl);
        expect(card.textContent).toContain('Bitte eine Art wählen.');

        const select = card.querySelector('select') as HTMLSelectElement;
        select.value = 'NACHT';
        select.dispatchEvent(new Event('change'));
        const hours = card.querySelector('input') as HTMLInputElement;
        hours.value = '9,25';
        hours.dispatchEvent(new Event('input'));
        fixture.detectChanges();
        (card.querySelector('.btn.primary') as HTMLButtonElement).click();
        const req = httpMock.expectOne(suggestionsUrl);
        expect(req.request.body.decisions).toEqual([
          { code: 'N9', approve: true, category: 'NACHT', hours: '9.25' },
        ]);
        req.flush(
          { errors: [{ field: 'decisions[0].hours', message: 'Stunden ungültig.' }] },
          { status: 400, statusText: 'Bad Request' },
        );
        await settle();
        expect(el().querySelector('.suggestion')?.textContent).toContain('Stunden ungültig.');
      });

      it('without a legend: no suggestions, only the question dialog', async () => {
        await read([]);
        expect(el().querySelector('app-import-code-suggestions')).toBeNull();
        expect(el().textContent).toContain('Code N9 unbekannt');
      });
    });

    it('does not mix Excel and pictures in one upload', () => {
      pick(xlsx('plan.xlsx'), photo('foto.jpg'));
      httpMock.expectNone(url);
      expect(el().querySelector('.alert')?.textContent).toContain('getrennt hochladen');
    });
  });

  it('takes an older Excel file (.xls) too', () => {
    pick(xlsx('Dienstplan Februar.XLS'));
    const req = httpMock.expectOne(url);
    expect((req.request.body as FormData).get('file')).toHaveProperty(
      'name',
      'Dienstplan Februar.XLS',
    );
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
      choose(cards()[2], 'Frei lassen');
    }

    it('shows what is still open only after the first try, and sends nothing then', async () => {
      await load();
      // the unknown code starts on "Frei lassen"; the two new people are open
      expect(el().querySelector('.send')?.textContent).toContain('1 von 3');
      expect(el().querySelector('.question .error')).toBeNull();
      importButton().click();
      await settle();
      httpMock.expectNone(importUrl);
      expect(el().querySelectorAll('.question.invalid').length).toBe(2);
      expect(el().querySelector('.send-error')?.textContent).toContain('2 markierten');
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
      expect(el().querySelector('.person-head h4')?.textContent?.trim()).toBe(
        'Muster, Anja: 1 Tag',
      );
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

  /** A minimal import result (nothing created or skipped, no rule violations). */
  const emptyResult = (layout: object | null = null) => ({
    scheduleId: 's1',
    month: '2026-12',
    created: { employees: [], stations: [], codes: [] },
    skipped: { people: [], cells: [] },
    ruleCheck: { hardCount: 0, softCount: 0, violations: [] },
    layout,
  });

  describe('layout of the file (any Excel)', () => {
    const sheet = {
      name: 'Plan',
      sheetNames: ['Plan', 'Legende'],
      rowCount: 5,
      rows: [
        ['Dienstplan Februar 2027'],
        [],
        ['Nr', 'Name', 'Vertrag', '01.02.', '02.02.'],
        ['1', 'Muster, Anna', '38,50 Std./Woche', 'F6', ''],
        ['2', 'Beispiel, Ben', '', '', 'F6'],
      ],
    };
    const asked = () =>
      preview({
        month: null,
        canImport: false,
        problems: [
          { level: 'ERROR', cell: null, message: 'Kopfzeile mit den Tagen nicht gefunden' },
        ],
        questions: [question({ id: 'layout', type: 'LAYOUT_MISSING', text: 'Aufbau?' })],
        layout: null,
        sheet,
      });
    const cell = (text: string) =>
      [...el().querySelectorAll('.sheet-box td')].find(
        (td) => td.textContent?.trim() === text,
      ) as HTMLElement;
    const readButton = () =>
      [...el().querySelectorAll('app-import-layout-editor button')].find((b) =>
        b.textContent?.includes('Mit diesem Aufbau lesen'),
      ) as HTMLButtonElement;

    it('shows the sheet, fills day 1 and the first name by clicking, and reads the file with it', async () => {
      pick(xlsx());
      await answer(asked());
      expect(el().querySelector('app-import-layout-editor')).not.toBeNull();
      expect(el().querySelector('.verdict.bad')?.textContent).toContain('Aufbau');
      expect(el().querySelector('.send')).toBeNull();
      // no "Frage" card for the layout: the form answers it
      expect(el().querySelector('.question')).toBeNull();

      cell('01.02.').click(); // step "Tag 1" is picked first
      fixture.detectChanges();
      cell('Muster, Anna').click(); // then "Name der ersten Person"
      fixture.detectChanges();
      cell('Beispiel, Ben').click(); // then "Name der zweiten Person": 1 row per person
      fixture.detectChanges();
      expect(cell('01.02.').getAttribute('data-role')).toBe('day1');
      expect(cell('Beispiel, Ben').getAttribute('data-role')).toBe('names');

      readButton().click();
      const req = httpMock.expectOne(url);
      const layout = JSON.parse(
        await ((req.request.body as FormData).get('layout') as Blob).text(),
      );
      expect(layout).toEqual(
        expect.objectContaining({
          sheet: 'Plan',
          dayHeaderRow: 3,
          firstDayColumn: 'D',
          nameColumn: 'B',
          firstPersonRow: 4,
          rowsPerPerson: 1,
          contract: null,
        }),
      );
      req.flush(
        preview({
          layout: { ...layout, rowsPerPerson: 1 },
          sheet,
          questions: [question({ id: 'person:5', type: 'NEW_PERSON', text: 'Neu.', row: 5 })],
        }),
      );
      await settle();
      expect(el().querySelector('app-import-layout-editor')).toBeNull();
      expect(el().textContent).toContain('Aufbau anpassen');

      // the import sends the same layout again
      const card = el().querySelector('.question') as HTMLElement;
      (card.querySelector('.option input') as HTMLInputElement).click(); // Anlegen
      fixture.detectChanges();
      (
        [...el().querySelectorAll('.send button')].find((b) =>
          b.textContent?.includes('Importieren'),
        ) as HTMLButtonElement
      ).click();
      const imp = httpMock.expectOne(importUrl);
      const sent = JSON.parse(await ((imp.request.body as FormData).get('layout') as Blob).text());
      expect(sent.nameColumn).toBe('B');
      imp.flush(
        emptyResult({ id: 'l1', name: 'Aufbau aus dienstplan-2026-12.xlsx', created: true }),
      );
      await settle();
      expect(el().querySelector('.done')?.textContent).toContain(
        'Aufbau gespeichert als „Aufbau aus dienstplan-2026-12.xlsx“',
      );
    });

    it('checks the form first, then shows the backend’s messages at the fields', async () => {
      pick(xlsx());
      await answer(asked());
      readButton().click();
      fixture.detectChanges();
      httpMock.expectNone(url);
      expect(el().querySelectorAll('app-import-layout-editor .field .error').length).toBe(4);

      cell('01.02.').click();
      fixture.detectChanges();
      cell('Muster, Anna').click();
      fixture.detectChanges();
      readButton().click();
      httpMock.expectOne(url).flush(
        {
          detail: 'Bitte die Eingaben prüfen',
          errors: [
            {
              field: 'layout.firstPersonRow',
              message: 'Die erste Person muss unter der Zeile mit den Tagen stehen',
            },
          ],
        },
        { status: 400, statusText: 'Bad Request' },
      );
      await settle();
      expect(el().querySelector('app-import-layout-editor')?.textContent).toContain(
        'Die erste Person muss unter der Zeile mit den Tagen stehen',
      );
      expect(el().querySelector('.alert')).toBeNull();
    });

    it('shows another sheet on request, without a layout', async () => {
      pick(xlsx());
      await answer(asked());
      const select = el().querySelector('app-import-layout-editor select') as HTMLSelectElement;
      select.value = 'Legende';
      select.dispatchEvent(new Event('change'));
      const req = httpMock.expectOne(url);
      const body = req.request.body as FormData;
      expect(body.get('sheet')).toBe('Legende');
      expect(body.has('layout')).toBe(false);
      req.flush({ ...asked(), sheet: { ...sheet, name: 'Legende', rows: [['F6 Frühdienst']] } });
      await settle();
      expect(cell('F6 Frühdienst')).toBeDefined();
    });

    it('names the saved layout the file was read with', async () => {
      pick(xlsx());
      await answer(preview({ sheet, savedLayout: { id: 'l1', name: 'Aufbau aus plan.xlsx' } }));
      expect(el().querySelector('.summary')?.textContent).toContain('„Aufbau aus plan.xlsx“');
    });
  });

  describe('cells with only a colour', () => {
    it('starts on "Frei lassen", offers the month’s codes and sends the chosen one', async () => {
      pick(xlsx());
      await answer(
        preview({
          people: [
            importedPerson({
              days: [{ date: '2026-12-01', code: null, marks: [], cell: 'C6', colour: 'FFC000' }],
            }),
          ],
          questions: [
            question({
              id: 'colour:FFC000',
              type: 'UNKNOWN_COLOUR',
              text: 'Was bedeutet diese Farbe?',
              code: 'FFC000',
              cells: ['C6'],
            }),
          ],
        }),
      );
      const card = el().querySelector('.question') as HTMLElement;
      expect(card.querySelector('.swatch')).not.toBeNull();
      const options = [...card.querySelectorAll('.option')];
      expect((options[0].querySelector('input') as HTMLInputElement).checked).toBe(true); // Frei lassen
      expect(el().querySelector('.send')?.textContent).toContain('1 von 1');
      const day = el().querySelector('.plan td.day') as HTMLElement;
      expect(day.style.backgroundColor).toBe('rgb(255, 192, 0)');

      (options[1].querySelector('input') as HTMLInputElement).click(); // Als Code eintragen
      fixture.detectChanges();
      const select = card.querySelector('select') as HTMLSelectElement;
      expect([...select.options].map((o) => o.textContent?.trim())).toContain('UR – Urlaub');
      select.value = 'UR';
      select.dispatchEvent(new Event('change'));
      fixture.detectChanges();
      (
        [...el().querySelectorAll('.send button')].find((b) =>
          b.textContent?.includes('Importieren'),
        ) as HTMLButtonElement
      ).click();
      const req = httpMock.expectOne(importUrl);
      const part = (req.request.body as FormData).get('answers') as Blob;
      expect(JSON.parse(await part.text()).answers).toEqual([
        { questionId: 'colour:FFC000', action: 'USE_CODE', code: 'UR' },
      ]);
      expect((req.request.body as FormData).has('layout')).toBe(false);
      req.flush(emptyResult());
      await settle();
    });
  });
});
