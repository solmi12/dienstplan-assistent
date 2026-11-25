import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Building } from '../employees/employee';
import { TEST_SETTINGS, provideTestSettings } from '../testing/test-settings';
import { station } from '../testing/test-employees';
import { validateStation } from './station-api';
import { StationForm } from './station-form';

describe('validateStation', () => {
  it('checks code and name like the backend', () => {
    expect(validateStation({ code: 'AB', name: 'Altbau' })).toEqual({});
    expect(validateStation({ code: ' ', name: '' })).toEqual({ code: 'Kürzel fehlt', name: 'Name fehlt' });
    expect(validateStation({ code: 'A B', name: 'x' }).code).toBe('Kürzel ohne Leerzeichen');
    expect(validateStation({ code: 'ABCDEFGHIJK', name: 'x' }).code).toBe('Höchstens 10 Zeichen');
  });
});

describe('StationForm', () => {
  let fixture: ComponentFixture<StationForm>;
  let httpMock: HttpTestingController;
  const url = `${TEST_SETTINGS.apiUrl}/buildings`;
  const el = () => fixture.nativeElement as HTMLElement;
  const saved: string[] = [];

  async function open(s: Building | null) {
    await TestBed.configureTestingModule({
      imports: [StationForm],
      providers: [provideHttpClient(), provideHttpClientTesting(), provideTestSettings()],
    }).compileComponents();
    httpMock = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(StationForm);
    fixture.componentRef.setInput('station', s);
    fixture.componentInstance.saved.subscribe((m) => saved.push(m));
    fixture.detectChanges();
    await fixture.whenStable();
  }

  function type(name: string, value: string) {
    const input = el().querySelector<HTMLInputElement>(`[formcontrolname="${name}"]`)!;
    input.value = value;
    input.dispatchEvent(new Event('input'));
  }
  const click = (text: string) =>
    [...el().querySelectorAll<HTMLButtonElement>('button')].find((b) => b.textContent?.trim() === text)!.click();
  const settle = () => new Promise((r) => setTimeout(r));

  beforeEach(() => (saved.length = 0));
  afterEach(() => httpMock.verify());

  it('adds a station', async () => {
    await open(null);
    type('code', ' TS ');
    type('name', 'Teststation');
    click('Speichern');
    await settle();
    const req = httpMock.expectOne({ method: 'POST', url });
    expect(req.request.body).toEqual({ code: 'TS', name: 'Teststation' });
    req.flush(station({}));
    await settle();
    expect(saved).toEqual(['Station TS gespeichert']);
  });

  it('changes code and name', async () => {
    await open(station({ id: 'b9' }));
    type('name', 'Neuer Name');
    click('Speichern');
    await settle();
    const req = httpMock.expectOne({ method: 'PUT', url: `${url}/b9` });
    expect(req.request.body).toEqual({ code: 'TS', name: 'Neuer Name' });
    req.flush(station({}));
    await settle();
  });

  it('shows field errors and sends nothing', async () => {
    await open(null);
    click('Speichern');
    await settle();
    fixture.detectChanges();
    expect([...el().querySelectorAll('.error')].map((e) => e.textContent?.trim())).toEqual(['Kürzel fehlt', 'Name fehlt']);
    httpMock.expectNone(url);
  });

  it('asks once more before deactivating and shows why the backend refuses (409)', async () => {
    await open(station({ id: 'b9' }));
    click('Deaktivieren');
    await fixture.whenStable();
    httpMock.expectNone(`${url}/b9/deactivate`);
    click('Wirklich deaktivieren?');
    await settle();
    httpMock
      .expectOne({ method: 'POST', url: `${url}/b9/deactivate` })
      .flush({ detail: 'Das ist die letzte aktive Station. Jedes Haus braucht mindestens eine.' }, { status: 409, statusText: 'Conflict' });
    await settle();
    fixture.detectChanges();
    expect(el().querySelector('.server-error')?.textContent).toContain('letzte aktive Station');
    expect(saved).toEqual([]);
    expect(el().textContent).toContain('Deaktivieren'); // armed state reset
  });

  it('activates an inactive station right away', async () => {
    await open(station({ id: 'b9', active: false }));
    click('Wieder aktivieren');
    await settle();
    httpMock.expectOne({ method: 'POST', url: `${url}/b9/activate` }).flush(station({}));
    await settle();
    expect(saved).toEqual(['Station TS wieder aktiv']);
  });
});
