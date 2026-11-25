import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { TEST_SETTINGS, provideTestSettings } from '../testing/test-settings';
import { TEST_BUILDINGS, employee } from '../testing/test-employees';
import { EmployeesPage } from './employees-page';

describe('EmployeesPage', () => {
  let fixture: ComponentFixture<EmployeesPage>;
  let httpMock: HttpTestingController;
  const url = `${TEST_SETTINGS.apiUrl}/employees`;
  const el = () => fixture.nativeElement as HTMLElement;
  const rows = () => [...el().querySelectorAll('.row')] as HTMLElement[];

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [EmployeesPage],
      providers: [provideHttpClient(), provideHttpClientTesting(), provideTestSettings()],
    }).compileComponents();
    httpMock = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(EmployeesPage);
    fixture.detectChanges(); // starts both requests
  });

  afterEach(() => httpMock.verify());

  /** Answers the open requests and waits until the page is rendered. */
  async function answer(people: object[], buildings = TEST_BUILDINGS) {
    httpMock.expectOne(`${TEST_SETTINGS.apiUrl}/buildings`).flush(buildings);
    httpMock.expectOne((r) => r.url === url).flush(people);
    await fixture.whenStable();
  }

  it('shows each person with title, group, building and contract hours as stored', async () => {
    await answer([
      employee({ name: 'Muster, Anna', title: 'Pflegefachkraft', group: 'FACHKRAFT', homeBuildingId: 'b2' }),
    ]);
    const row = rows()[0];
    expect(row.querySelector('.name')?.textContent).toContain('Muster, Anna');
    expect(row.querySelector('.title')?.textContent).toContain('Pflegefachkraft');
    expect(row.querySelector('.tag.group')?.textContent).toContain('Fachkraft');
    expect(row.textContent).toContain('NB');
    expect(row.querySelector('.hours')?.textContent).toContain('Vollzeit · 40,00 Std./Woche');
    expect(el().querySelector('.setup-hint')).toBeNull();
  });

  it('flags a missing group and contract and counts them, without guessing', async () => {
    await answer([
      employee({ name: 'Beispiel, Bert', group: null, contract: null, missingSetup: ['GROUP', 'CONTRACT'], needsSetup: true }),
      employee({ name: 'Muster, Anna' }),
    ]);
    const bert = rows()[0];
    const setup = [...bert.querySelectorAll('.tag.setup')].map((t) => t.textContent?.trim());
    expect(setup).toEqual(['Gruppe fehlt', 'Vertrag fehlt']);
    expect(bert.querySelector('.tag.group')).toBeNull();
    expect(bert.querySelector('.hours.none')).not.toBeNull();
    expect(el().querySelector('.setup-hint')?.textContent).toContain('1 Person');
  });

  it('shows when a contract starts later', async () => {
    const contract = { id: 'c', name: 'Teilzeit', hours: '20.00', period: 'WOCHE' as const, validFrom: '2999-01-01', validTo: null };
    await answer([employee({ contract })]);
    expect(rows()[0].querySelector('.dates')?.textContent).toContain('ab 01.01.2999');
  });

  it('filters by the search field', async () => {
    await answer([employee({ name: 'Muster, Anna' }), employee({ name: 'Beispiel, Bert', title: 'Pflegehilfskraft' })]);
    const input = el().querySelector('input[type=search]') as HTMLInputElement;
    input.value = 'hilf';
    input.dispatchEvent(new Event('input'));
    await fixture.whenStable();
    expect(rows().map((r) => r.querySelector('.name')?.textContent)).toEqual(['Beispiel, Bert']);
    expect(el().querySelector('.count')?.textContent).toContain('1 Person');
  });

  it('asks for inactive people only when the switch is on', async () => {
    await answer([employee({})]);
    const toggle = el().querySelector('.switch input') as HTMLInputElement;
    toggle.checked = true;
    toggle.dispatchEvent(new Event('change'));
    fixture.detectChanges();
    const req = httpMock.expectOne((r) => r.url === url);
    expect(req.request.params.get('includeInactive')).toBe('true');
    req.flush([employee({ active: false })]);
    await fixture.whenStable();
    expect(rows()[0].classList).toContain('inactive');
    expect(rows()[0].textContent).toContain('inaktiv');
  });

  it('explains a missing permission (403) instead of a connection error', async () => {
    httpMock.expectOne(`${TEST_SETTINGS.apiUrl}/buildings`).flush('no', { status: 403, statusText: 'Forbidden' });
    httpMock.expectOne((r) => r.url === url).flush('no', { status: 403, statusText: 'Forbidden' });
    await fixture.whenStable();
    expect(el().querySelector('.state-title')?.textContent).toContain('Keine Berechtigung');
  });

  it('offers a retry when loading fails', async () => {
    httpMock.expectOne(`${TEST_SETTINGS.apiUrl}/buildings`).flush([]);
    httpMock.expectOne((r) => r.url === url).flush('down', { status: 503, statusText: 'Service Unavailable' });
    await fixture.whenStable();
    expect(el().querySelector('.state-title')?.textContent).toContain('konnten nicht geladen werden');
    (el().querySelector('.state button') as HTMLButtonElement).click();
    fixture.detectChanges(); // sends the reload
    httpMock.expectOne((r) => r.url === url).flush([employee({})]);
    await fixture.whenStable();
    expect(rows().length).toBe(1);
  });

  it('says so when there is nobody yet', async () => {
    await answer([]);
    expect(el().querySelector('.state-title')?.textContent).toContain('Noch keine Mitarbeitenden');
  });
});
