import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { CurrentUser } from '../auth/current-user';
import { TEST_SETTINGS, provideTestSettings } from '../testing/test-settings';
import { TEST_BUILDINGS } from '../testing/test-employees';
import { todayIso } from '../shiftcodes/shift-code';
import { StaffingLine, StaffingList, firstOfNextMonth } from './staffing';
import { StaffingPage } from './staffing-page';

describe('StaffingPage', () => {
  let fixture: ComponentFixture<StaffingPage>;
  let httpMock: HttpTestingController;
  const url = `${TEST_SETTINGS.apiUrl}/staffing-requirements`;
  const el = () => fixture.nativeElement as HTMLElement;
  const isPdl = signal(true);

  /** Invented test numbers, not real staffing. */
  const SAVED: StaffingLine[] = [
    { id: 'l1', buildingId: 'b1', category: 'FRUEH', minFachkraft: 1, minHelfer: 2, idealFachkraft: 2, idealHelfer: null },
  ];

  beforeEach(async () => {
    isPdl.set(true);
    await TestBed.configureTestingModule({
      imports: [StaffingPage],
      providers: [
        provideRouter([]),
        provideHttpClient(),
        provideHttpClientTesting(),
        provideTestSettings(),
        { provide: CurrentUser, useValue: { isPdl } },
      ],
    }).compileComponents();
    httpMock = TestBed.inject(HttpTestingController);
  });

  afterEach(() => httpMock.verify());

  const list = (requirements: StaffingLine[], o: Partial<StaffingList> = {}): StaffingList => ({
    validFrom: '2026-11-01',
    validTo: null,
    requirements,
    ...o,
  });
  /** The GET for the list of one day. */
  const getFor = (date: string) => httpMock.expectOne((r) => r.method === 'GET' && r.url === url && r.params.get('date') === date);

  async function render(lines: StaffingLine[] = SAVED, o: Partial<StaffingList> = {}) {
    fixture = TestBed.createComponent(StaffingPage);
    fixture.detectChanges();
    getFor(todayIso()).flush(list(lines, o));
    httpMock.expectOne((r) => r.url === `${TEST_SETTINGS.apiUrl}/buildings` && r.params.get("includeInactive") === "true").flush(TEST_BUILDINGS);
    await fixture.whenStable();
  }

  /** The input for station table `t` (0 = Altbau), shift row `r` (0 = Früh), column `c` (0..3). */
  const input = (t: number, r: number, c: number) =>
    el().querySelectorAll('section.station')[t].querySelectorAll('tbody tr')[r].querySelectorAll('input')[c] as HTMLInputElement;

  async function type(t: number, r: number, c: number, value: string) {
    const i = input(t, r, c);
    i.value = value;
    i.dispatchEvent(new Event('input'));
    await fixture.whenStable();
  }

  const button = (text: string) =>
    [...el().querySelectorAll<HTMLButtonElement>('button')].find((b) => b.textContent?.trim() === text)!;
  const settle = () => new Promise((r) => setTimeout(r));

  it('shows one table per station plus "alle Stationen zusammen", with shifts and both column groups', async () => {
    await render();
    const titles = [...el().querySelectorAll('section.station h2')].map((h) => h.textContent?.trim());
    expect(titles).toEqual(['Altbau (AB)', 'Neubau (NB)', 'Alle Stationen zusammen']);
    const head = el().querySelector('thead')!.textContent!;
    expect(head).toContain('Minimum');
    expect(head).toContain('Besser');
    const shifts = [...el().querySelectorAll('section.station')[0].querySelectorAll('tbody th')].map((t) => t.textContent);
    expect(shifts).toEqual(['Früh', 'Spät', 'Nacht', 'Geteilt']);
    expect([0, 1, 2, 3].map((c) => input(0, 0, c).value)).toEqual(['1', '2', '2', '']);
    expect(input(1, 0, 0).value).toBe(''); // Neubau Früh: not set
  });

  it('saves the whole list, leaving out empty rows', async () => {
    await render();
    expect(button('Besetzung speichern').disabled).toBe(true); // nothing changed yet
    await type(2, 2, 0, '1'); // all stations, Nacht
    await type(2, 2, 1, '0');
    button('Besetzung speichern').click();
    await settle();

    const req = httpMock.expectOne({ method: 'PUT', url });
    const validFrom = firstOfNextMonth(todayIso());
    expect(req.request.body).toEqual({
      validFrom,
      requirements: [
        { buildingId: 'b1', category: 'FRUEH', minFachkraft: 1, minHelfer: 2, idealFachkraft: 2, idealHelfer: null },
        { buildingId: null, category: 'NACHT', minFachkraft: 1, minHelfer: 0, idealFachkraft: null, idealHelfer: null },
      ],
    });
    req.flush(list([], { validFrom }));
    await settle();
    fixture.detectChanges(); // shows the list just saved: the day it starts
    getFor(validFrom).flush(list([], { validFrom }));
    await fixture.whenStable();
    const [y, m] = validFrom.split('-');
    expect(el().querySelector('.toast')?.textContent).toContain(`Besetzung ab 01.${m}.${y} gespeichert`);
    expect(el().querySelector('.period')?.textContent).toContain(`Gültig ab 01.${m}.${y}`);
  });

  it('marks wrong cells and sends nothing', async () => {
    await render();
    await type(0, 0, 2, '0'); // besser below minimum
    button('Besetzung speichern').click();
    await settle();
    fixture.detectChanges();
    expect(el().querySelector('.error')?.textContent).toContain('Nicht unter dem Minimum');
    expect(input(0, 0, 2).getAttribute('aria-invalid')).toBe('true');
    httpMock.expectNone({ method: 'PUT', url });
  });

  it('puts backend field errors on the cell that was sent', async () => {
    await render();
    await type(0, 0, 1, '3');
    button('Besetzung speichern').click();
    await settle();
    httpMock
      .expectOne({ method: 'PUT', url })
      .flush(
        { detail: 'Helfer: 0 oder mehr', errors: [{ field: 'requirements[0].minHelfer', message: 'Helfer: 0 oder mehr' }] },
        { status: 400, statusText: 'Bad Request' },
      );
    await settle();
    fixture.detectChanges();
    expect(input(0, 0, 1).getAttribute('aria-invalid')).toBe('true');
    expect(el().querySelector('.server-error')?.textContent).toContain('Helfer: 0 oder mehr');
  });

  it('discards changes', async () => {
    await render();
    await type(0, 0, 0, '5');
    button('Änderungen verwerfen').click();
    await fixture.whenStable();
    expect(input(0, 0, 0).value).toBe('1');
    expect(button('Besetzung speichern').disabled).toBe(true);
  });

  it('shows numbers as text to a WBL, "–" where not set', async () => {
    isPdl.set(false);
    await render();
    expect(el().querySelector('table input')).toBeNull(); // the day picker above is for everyone
    expect(el().querySelector('.actions')).toBeNull();
    const firstRow = el().querySelectorAll('section.station')[0].querySelectorAll('tbody tr')[0];
    expect([...firstRow.querySelectorAll('.value')].map((v) => v.textContent?.trim())).toEqual(['1', '2', '2', '–']);
  });

  /** The "Gültig ab" input of the save bar. */
  const validFromInput = () => el().querySelector('.valid-from input') as HTMLInputElement;
  async function setValidFrom(value: string) {
    validFromInput().value = value;
    validFromInput().dispatchEvent(new Event('change'));
    await fixture.whenStable();
  }

  it('says since when the list applies, and until when if a later list exists', async () => {
    await render(SAVED, { validFrom: '2026-11-01', validTo: '2026-12-31' });
    expect(el().querySelector('.period')?.textContent?.trim()).toBe('Gültig ab 01.11.2026 bis 31.12.2026');
  });

  it('says when nothing is saved for the day', async () => {
    await render([], { validFrom: null, validTo: null });
    expect(el().querySelector('.period')?.textContent).toContain('Für diesen Tag ist noch keine Besetzung gespeichert.');
    expect(input(0, 0, 0).value).toBe('');
  });

  it('loads the list of another day', async () => {
    await render();
    const day = el().querySelector('.date-field input') as HTMLInputElement;
    day.value = '2026-06-15';
    day.dispatchEvent(new Event('change'));
    fixture.detectChanges();
    getFor('2026-06-15').flush(list([], { validFrom: null }));
    await fixture.whenStable();
    expect(el().querySelector('.period')?.textContent).toContain('noch keine Besetzung');
  });

  it('suggests the 1st of next month as "Gültig ab", with the hint about older plans', async () => {
    await render();
    expect(validFromInput().value).toBe(firstOfNextMonth(todayIso()));
    expect(el().querySelector('.actions')?.textContent).toContain(
      'Ältere Pläne werden weiter mit der damals gültigen Besetzung geprüft.',
    );
  });

  it('needs "Gültig ab" and sends nothing without it', async () => {
    await render();
    await type(0, 0, 0, '2');
    await setValidFrom('');
    button('Besetzung speichern').click();
    await settle();
    fixture.detectChanges();
    expect(el().querySelector('.valid-from .error')?.textContent).toBe('Gültig ab fehlt');
    expect(validFromInput().getAttribute('aria-invalid')).toBe('true');
    httpMock.expectNone({ method: 'PUT', url });
  });

  it('sends the chosen day and saves on the day already shown with a reload', async () => {
    await render();
    await type(0, 0, 0, '2');
    await setValidFrom(todayIso());
    button('Besetzung speichern').click();
    await settle();
    const req = httpMock.expectOne({ method: 'PUT', url });
    expect(req.request.body.validFrom).toBe(todayIso());
    req.flush(list(SAVED, { validFrom: todayIso() }));
    await settle();
    fixture.detectChanges();
    getFor(todayIso()).flush(list(SAVED, { validFrom: todayIso() }));
    await fixture.whenStable();
  });

  it('shows the 409 text at "Gültig ab" (a later list exists)', async () => {
    await render();
    await type(0, 0, 0, '2');
    await setValidFrom('2026-12-01');
    button('Besetzung speichern').click();
    await settle();
    const text = 'Es gibt schon eine Besetzung ab 01.01.2027. Gültig ab darf nicht davor liegen.';
    httpMock.expectOne({ method: 'PUT', url }).flush({ detail: text }, { status: 409, statusText: 'Conflict' });
    await settle();
    fixture.detectChanges();
    expect(el().querySelector('.valid-from .error')?.textContent).toBe(text);
    expect(validFromInput().getAttribute('aria-invalid')).toBe('true');
    expect(el().querySelector('.server-error')?.textContent).toBe('Bitte „Gültig ab“ prüfen.');
  });

  it('shows the backend field error "validFrom" at "Gültig ab"', async () => {
    await render();
    await type(0, 0, 0, '2');
    button('Besetzung speichern').click();
    await settle();
    httpMock
      .expectOne({ method: 'PUT', url })
      .flush(
        { detail: 'Gültig ab fehlt', errors: [{ field: 'validFrom', message: 'Gültig ab fehlt' }] },
        { status: 400, statusText: 'Bad Request' },
      );
    await settle();
    fixture.detectChanges();
    expect(el().querySelector('.valid-from .error')?.textContent).toBe('Gültig ab fehlt');
  });
});
