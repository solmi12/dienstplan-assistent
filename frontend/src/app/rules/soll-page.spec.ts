import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { CurrentUser } from '../auth/current-user';
import { TEST_SETTINGS, provideTestSettings } from '../testing/test-settings';
import { SollCurrent, SollSuggestion } from './soll';
import { SollPage } from './soll-page';

describe('SollPage', () => {
  let fixture: ComponentFixture<SollPage>;
  let http: HttpTestingController;
  const url = `${TEST_SETTINGS.apiUrl}/soll-formula`;
  const el = () => fixture.nativeElement as HTMLElement;
  const isPdl = signal(true);

  const SUGGESTION: SollSuggestion = {
    months: ['2026-11', '2026-12'],
    week: {
      observations: 20,
      recommended: 'AVERAGE_WEEKS',
      candidates: [
        { formula: 'AVERAGE_WEEKS', label: 'Testformel Ø Wochen', matched: 18, total: 20 },
        { formula: 'WEEKDAYS', label: 'Testformel Werktage', matched: 3, total: 20 },
      ],
      mismatches: [
        {
          name: 'Test, Anna',
          month: '2026-11',
          contract: '27,00 Std./Woche',
          soll: 117,
          computed: 116.99,
        },
      ],
    },
    year: {
      observations: 0,
      recommended: null,
      candidates: [{ formula: 'YEAR_TWELFTH', label: 'Testformel Zwölftel', matched: 0, total: 0 }],
      mismatches: [],
    },
  };

  beforeEach(() => {
    isPdl.set(true);
    TestBed.configureTestingModule({
      imports: [SollPage],
      providers: [
        provideRouter([]),
        provideHttpClient(),
        provideHttpClientTesting(),
        provideTestSettings(),
        { provide: CurrentUser, useValue: { isPdl } },
      ],
    });
    http = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(SollPage);
    fixture.detectChanges();
  });

  afterEach(() => http.verify());

  async function settle() {
    await new Promise((resolve) => setTimeout(resolve));
    fixture.detectChanges();
    await new Promise((resolve) => setTimeout(resolve));
    fixture.detectChanges();
  }
  async function load(current: SollCurrent = { week: null, year: null }, suggestion = SUGGESTION) {
    http.expectOne((r) => r.url === url).flush(current);
    http.expectOne(`${url}/suggestion`).flush(suggestion);
    await settle();
  }
  const cards = () => [...el().querySelectorAll<HTMLElement>('section.card')];
  const button = (card: HTMLElement, text: string) =>
    [...card.querySelectorAll<HTMLButtonElement>('button')].find(
      (b) => b.textContent?.trim() === text,
    );

  it('shows both periods: nothing confirmed, the recommended formula preselected, the misses', async () => {
    await load();
    expect(el().querySelector('.source')?.textContent).toContain('November 2026 – Dezember 2026');
    const [week, year] = cards();
    expect(week.querySelector('.confirmed')?.textContent).toContain('Noch keine Formel bestätigt');
    const options = [...week.querySelectorAll('label.formula')];
    expect(options[0].textContent).toContain('Testformel Ø Wochen');
    expect(options[0].textContent).toContain('Empfohlen');
    expect(options[0].textContent).toContain('passt bei 18 von 20');
    expect(options[0].querySelector<HTMLInputElement>('input')!.checked).toBe(true);
    expect(week.querySelector<HTMLInputElement>('input[type="date"]')!.value).toBe('2026-11-01');
    expect(week.querySelector('.mismatches summary')?.textContent).toContain('1 Personen-Monate');
    expect([...week.querySelectorAll('.mismatches td')].map((t) => t.textContent?.trim())).toEqual([
      'Test, Anna',
      'November 2026',
      '27,00 Std./Woche',
      '117,00',
      '116,99',
    ]);
    expect(year.textContent).toContain('keine passenden Verträge');
    expect(year.querySelector<HTMLInputElement>('input[type="radio"]')!.checked).toBe(false);
  });

  it('confirms the chosen formula from the chosen day and reloads', async () => {
    await load();
    const week = cards()[0];
    week
      .querySelectorAll<HTMLInputElement>('input[type="radio"]')[1]
      .dispatchEvent(new Event('change'));
    const date = week.querySelector<HTMLInputElement>('input[type="date"]')!;
    date.value = '2027-01-01';
    date.dispatchEvent(new Event('change'));
    fixture.detectChanges();
    button(week, 'Bestätigen')!.click();
    const req = http.expectOne((r) => r.method === 'PUT' && r.url === `${url}/WOCHE`);
    expect(req.request.body).toEqual({ formula: 'WEEKDAYS', validFrom: '2027-01-01' });
    req.flush({
      period: 'WOCHE',
      formula: 'WEEKDAYS',
      label: 'Testformel Werktage',
      validFrom: '2027-01-01',
    });
    await settle();
    http
      .expectOne((r) => r.method === 'GET' && r.url === url)
      .flush({
        week: {
          period: 'WOCHE',
          formula: 'WEEKDAYS',
          label: 'Testformel Werktage',
          validFrom: '2027-01-01',
        },
        year: null,
      });
    await settle();
    expect(cards()[0].querySelector('.confirmed')?.textContent).toContain('Testformel Werktage');
    expect(cards()[0].querySelector('.confirmed')?.textContent).toContain('01.01.2027');
    expect(el().querySelector('.toast')?.textContent).toBe(
      'Soll-Formel (Woche) ab 01.01.2027 gespeichert',
    );
    expect(button(cards()[0], 'Speichern')).toBeTruthy();
  });

  it('asks for a formula when none matches; a refusal is shown in the card', async () => {
    await load();
    const year = cards()[1];
    button(year, 'Bestätigen')!.click();
    fixture.detectChanges();
    expect(year.querySelector('.error')?.textContent).toBe('Bitte eine Formel wählen');
    http.expectNone(`${url}/JAHR`);

    year.querySelector<HTMLInputElement>('input[type="radio"]')!.dispatchEvent(new Event('change'));
    button(year, 'Bestätigen')!.click();
    http
      .expectOne((r) => r.method === 'PUT')
      .flush({ detail: 'Testtext zu früh' }, { status: 409, statusText: 'Conflict' });
    await settle();
    expect(year.querySelector('.error[role="alert"]')?.textContent).toBe('Testtext zu früh');
  });

  it('shows the WBL the formulas without choices or buttons', async () => {
    isPdl.set(false);
    await load();
    expect(el().querySelector('input[type="radio"]')).toBeNull();
    expect(el().querySelector('.save-row')).toBeNull();
    expect(cards()[0].textContent).toContain('Empfohlen');
  });
});
