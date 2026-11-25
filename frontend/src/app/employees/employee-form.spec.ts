import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { TEST_SETTINGS, provideTestSettings } from '../testing/test-settings';
import { TEST_BUILDINGS, employee } from '../testing/test-employees';
import { Employee } from './employee';
import { EmployeeForm } from './employee-form';

describe('EmployeeForm', () => {
  let fixture: ComponentFixture<EmployeeForm>;
  let httpMock: HttpTestingController;
  const url = `${TEST_SETTINGS.apiUrl}/employees`;
  const el = () => fixture.nativeElement as HTMLElement;
  const saved: string[] = [];

  async function open(person: Employee | null) {
    await TestBed.configureTestingModule({
      imports: [EmployeeForm],
      providers: [provideHttpClient(), provideHttpClientTesting(), provideTestSettings()],
    }).compileComponents();
    httpMock = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(EmployeeForm);
    fixture.componentRef.setInput('employee', person);
    fixture.componentRef.setInput('buildings', TEST_BUILDINGS);
    fixture.componentInstance.saved.subscribe((m) => saved.push(m));
    fixture.detectChanges();
    await fixture.whenStable();
  }

  const control = <T extends HTMLElement>(name: string) => el().querySelector<T>(`[formcontrolname="${name}"]`)!;

  function type(name: string, value: string) {
    const input = control<HTMLInputElement | HTMLSelectElement>(name);
    input.value = value;
    input.dispatchEvent(new Event('input'));
    input.dispatchEvent(new Event('change'));
  }

  async function tick(name: string) {
    control<HTMLInputElement>(name).click();
    await fixture.whenStable();
  }

  function click(text: string) {
    [...el().querySelectorAll<HTMLButtonElement>('button')].find((b) => b.textContent?.trim() === text)!.click();
  }

  const settle = () => new Promise((r) => setTimeout(r));
  const errorText = () => [...el().querySelectorAll('.error')].map((e) => e.textContent?.trim());

  beforeEach(() => (saved.length = 0));
  afterEach(() => httpMock.verify());

  it('creates a person with the first contract, hours as written', async () => {
    await open(null);
    type('name', 'Beispiel, Bert');
    type('title', 'Pflegehilfskraft');
    type('group', 'HELFER');
    type('building', 'b2');
    await tick('withContract');
    type('contractName', 'Teilzeit');
    type('hours', '27,00');
    type('validFrom', '2026-12-01');
    click('Speichern');
    await settle();

    const req = httpMock.expectOne({ method: 'POST', url });
    expect(req.request.body).toEqual({
      name: 'Beispiel, Bert',
      title: 'Pflegehilfskraft',
      group: 'HELFER',
      homeBuildingId: 'b2',
      contract: { name: 'Teilzeit', hours: '27.00', period: 'WOCHE', validFrom: '2026-12-01' },
    });
    req.flush(employee({ name: 'Beispiel, Bert' }));
    await settle();
    expect(saved).toEqual(['Beispiel, Bert gespeichert']);
  });

  it('offers the buildings and "not set" for group and building, nothing pre-selected', async () => {
    await open(null);
    const options = [...control<HTMLSelectElement>('building').options].map((o) => o.textContent?.trim());
    expect(options).toEqual(['– noch nicht festgelegt –', 'Altbau (AB)', 'Neubau (NB)']);
    expect(control<HTMLSelectElement>('group').value).toBe('');
    expect(el().textContent).toContain('Ohne Gruppe zählt die Person bei der Besetzung nicht');
  });

  it('changes name, title, group and building, but never the contract', async () => {
    await open(employee({ id: 'e1', name: 'Muster, Anna', group: null, homeBuildingId: null }));
    expect(control('withContract')).toBeNull(); // contract changes go through "Neuer Vertrag"
    type('group', 'FACHKRAFT');
    type('building', 'b1');
    click('Speichern');
    await settle();

    const req = httpMock.expectOne({ method: 'PUT', url: `${url}/e1` });
    expect(req.request.body).toMatchObject({ group: 'FACHKRAFT', homeBuildingId: 'b1', contract: null });
    req.flush(employee({}));
    await settle();
    expect(saved).toEqual(['Muster, Anna gespeichert']);
  });

  it('shows field errors and sends nothing when inputs are missing', async () => {
    await open(null);
    await tick('withContract');
    click('Speichern');
    await settle();
    fixture.detectChanges();
    expect(errorText()).toEqual(['Name fehlt', 'Vertragsname fehlt', 'Stunden fehlen']);
    httpMock.expectNone(url);
  });

  it("shows the backend's message next to each field", async () => {
    await open(null);
    type('name', 'Beispiel, Bert');
    click('Speichern');
    await settle();
    httpMock.expectOne({ method: 'POST', url }).flush(
      { detail: 'Gebäude nicht gefunden', errors: [{ field: 'homeBuildingId', message: 'Gebäude nicht gefunden' }] },
      { status: 400, statusText: 'Bad Request' },
    );
    await settle();
    fixture.detectChanges();
    expect(errorText()).toEqual(['Gebäude nicht gefunden']);
    expect(el().querySelector('.server-error')?.textContent).toContain('Bitte die markierten Felder prüfen');
    expect(saved).toEqual([]);
  });

  it('shows a general message when saving fails without field errors', async () => {
    await open(null);
    type('name', 'Beispiel, Bert');
    click('Speichern');
    await settle();
    httpMock.expectOne({ method: 'POST', url }).flush('no', { status: 403, statusText: 'Forbidden' });
    await settle();
    fixture.detectChanges();
    expect(el().querySelector('.server-error')?.textContent).toContain('Berechtigung');
  });
});
