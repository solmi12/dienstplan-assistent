import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { CurrentUser } from '../auth/current-user';
import { TEST_SETTINGS, provideTestSettings } from '../testing/test-settings';
import { TEST_BUILDINGS } from '../testing/test-employees';
import { StaffingLine } from './staffing';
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

  async function render(lines: StaffingLine[] = SAVED) {
    fixture = TestBed.createComponent(StaffingPage);
    fixture.detectChanges();
    httpMock.expectOne(url).flush(lines);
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
    expect(req.request.body).toEqual({
      requirements: [
        { buildingId: 'b1', category: 'FRUEH', minFachkraft: 1, minHelfer: 2, idealFachkraft: 2, idealHelfer: null },
        { buildingId: null, category: 'NACHT', minFachkraft: 1, minHelfer: 0, idealFachkraft: null, idealHelfer: null },
      ],
    });
    req.flush([]);
    await settle();
    fixture.detectChanges(); // sends the reload
    httpMock.expectOne(url).flush([]); // reloads
    await fixture.whenStable();
    expect(el().querySelector('.toast')?.textContent).toContain('Besetzung gespeichert');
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
    expect(el().querySelector('input')).toBeNull();
    expect(el().querySelector('.actions')).toBeNull();
    const firstRow = el().querySelectorAll('section.station')[0].querySelectorAll('tbody tr')[0];
    expect([...firstRow.querySelectorAll('.value')].map((v) => v.textContent?.trim())).toEqual(['1', '2', '2', '–']);
  });
});
