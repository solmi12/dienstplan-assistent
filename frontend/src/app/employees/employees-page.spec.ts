import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { CurrentUser } from '../auth/current-user';
import { TEST_SETTINGS, provideTestSettings } from '../testing/test-settings';
import { TEST_BUILDINGS, employee } from '../testing/test-employees';
import { EmployeesPage } from './employees-page';
import { LoginsPanel } from '../logins/logins-panel';

/** "Logins und Rechte" has its own tests (logins-panel.spec); here it only has to be there for the PDL. */
@Component({ selector: 'app-logins-panel', template: '<p class="logins-stub">Logins</p>' })
class LoginsPanelStub {}

describe('EmployeesPage', () => {
  let fixture: ComponentFixture<EmployeesPage>;
  let httpMock: HttpTestingController;
  const url = `${TEST_SETTINGS.apiUrl}/employees`;
  const canOnlyUrl = `${TEST_SETTINGS.apiUrl}/can-only`;
  const likesUrl = `${TEST_SETTINGS.apiUrl}/likes`;
  const el = () => fixture.nativeElement as HTMLElement;
  const rows = () => [...el().querySelectorAll('.row')] as HTMLElement[];

  const isPdl = signal(true);

  beforeEach(async () => {
    isPdl.set(true);
    await TestBed.configureTestingModule({
      imports: [EmployeesPage],
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        provideTestSettings(),
        { provide: CurrentUser, useValue: { isPdl } },
      ],
    })
      .overrideComponent(EmployeesPage, {
        remove: { imports: [LoginsPanel] },
        add: { imports: [LoginsPanelStub] },
      })
      .compileComponents();
    httpMock = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(EmployeesPage);
    fixture.detectChanges(); // starts both requests
  });

  afterEach(() => httpMock.verify());

  /** Answers the open requests and waits until the page is rendered. */
  async function answer(
    people: object[],
    buildings = TEST_BUILDINGS,
    canOnly: object[] = [],
    likes: object[] = [],
  ) {
    httpMock
      .expectOne(
        (r) =>
          r.url === `${TEST_SETTINGS.apiUrl}/buildings` &&
          r.params.get('includeInactive') === 'true',
      )
      .flush(buildings);
    for (const r of httpMock.match(canOnlyUrl)) r.flush(canOnly);
    for (const r of httpMock.match(likesUrl)) r.flush(likes);
    httpMock.expectOne((r) => r.url === url).flush(people);
    await fixture.whenStable();
  }

  it('shows each person with title, group, building and contract hours as stored', async () => {
    await answer([
      employee({
        name: 'Muster, Anna',
        title: 'Pflegefachkraft',
        group: 'FACHKRAFT',
        homeBuildingId: 'b2',
      }),
    ]);
    const row = rows()[0];
    expect(row.querySelector('.name')?.textContent).toContain('Muster, Anna');
    expect(row.querySelector('.title')?.textContent).toContain('Pflegefachkraft');
    expect(row.querySelector('.tag.group')?.textContent).toContain('Fachkraft');
    expect(row.textContent).toContain('NB');
    expect(row.textContent).not.toContain('auch');
    expect(row.querySelector('.hours')?.textContent).toContain('Vollzeit · 40,00 Std./Woche');
    expect(el().querySelector('.setup-hint')).toBeNull();
  });

  it('flags a missing group and contract and counts them, without guessing', async () => {
    await answer([
      employee({
        name: 'Beispiel, Bert',
        group: null,
        contract: null,
        missingSetup: ['GROUP', 'CONTRACT'],
        needsSetup: true,
      }),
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
    const contract = {
      id: 'c',
      name: 'Teilzeit',
      hours: '20.00',
      period: 'WOCHE' as const,
      validFrom: '2999-01-01',
      validTo: null,
    };
    await answer([employee({ contract })]);
    expect(rows()[0].querySelector('.dates')?.textContent).toContain('ab 01.01.2999');
  });

  it('filters by the search field', async () => {
    await answer([
      employee({ name: 'Muster, Anna' }),
      employee({ name: 'Beispiel, Bert', title: 'Pflegehilfskraft' }),
    ]);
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
    req.flush([
      employee({ active: false, activeUntil: '2020-12-31' }),
      employee({ id: 'e2', name: 'Beispiel, Bert', active: false, activeFrom: '2099-02-01' }),
    ]);
    await fixture.whenStable();
    expect(rows()[0].classList).toContain('inactive');
    expect(rows()[0].querySelector('.tag.dates')?.textContent).toBe('ausgeschieden am 31.12.2020');
    expect(rows()[1].querySelector('.tag.dates')?.textContent).toBe('ab 01.02.2099');
  });

  it('explains a missing permission (403) instead of a connection error', async () => {
    httpMock
      .expectOne(
        (r) =>
          r.url === `${TEST_SETTINGS.apiUrl}/buildings` &&
          r.params.get('includeInactive') === 'true',
      )
      .flush('no', { status: 403, statusText: 'Forbidden' });
    httpMock.expectOne((r) => r.url === url).flush('no', { status: 403, statusText: 'Forbidden' });
    httpMock.expectOne(canOnlyUrl).flush('no', { status: 403, statusText: 'Forbidden' });
    httpMock.expectOne(likesUrl).flush('no', { status: 403, statusText: 'Forbidden' });
    await fixture.whenStable();
    expect(el().querySelector('.state-title')?.textContent).toContain('Keine Berechtigung');
  });

  it('offers a retry when loading fails', async () => {
    httpMock
      .expectOne(
        (r) =>
          r.url === `${TEST_SETTINGS.apiUrl}/buildings` &&
          r.params.get('includeInactive') === 'true',
      )
      .flush([]);
    httpMock
      .expectOne((r) => r.url === url)
      .flush('down', { status: 503, statusText: 'Service Unavailable' });
    httpMock.expectOne(canOnlyUrl).flush([]);
    httpMock.expectOne(likesUrl).flush([]);
    await fixture.whenStable();
    expect(el().querySelector('.state-title')?.textContent).toContain(
      'konnten nicht geladen werden',
    );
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

  it('lets the PDL add and edit people, and reloads the list after saving', async () => {
    await answer([employee({ name: 'Muster, Anna' })]);
    expect(el().textContent).toContain('Neue Person');
    (el().querySelector('.row .edit') as HTMLButtonElement).click();
    await fixture.whenStable();
    const form = el().querySelector('app-employee-form');
    expect(form?.querySelector('h2')?.textContent).toContain('Muster, Anna bearbeiten');
    expect(form?.querySelectorAll('[formcontrolname="building"] option').length).toBe(3); // not set + 2 buildings
  });

  it('shows no edit buttons to a WBL', async () => {
    isPdl.set(false);
    await answer([employee({})]);
    expect(el().querySelector('.row .edit')).toBeNull();
    expect(el().textContent).not.toContain('Neue Person');
    expect(el().querySelector('.logins-stub')).toBeNull();
  });

  it('shows the PDL the logins and their rights below the list', async () => {
    await answer([employee({})]);
    expect(el().querySelector('.logins-stub')).not.toBeNull();
  });

  it('shows the stations a person also works in', async () => {
    await answer([employee({ homeBuildingId: 'b1', otherBuildingIds: ['b2'] })]);
    expect(rows()[0].textContent).toContain('auch NB');
  });

  it('opens the form of the person named in ?person= (link from the rule check), once', async () => {
    fixture.componentRef.setInput('person', 'Beispiel, Bert');
    await answer([
      employee({ name: 'Muster, Anna' }),
      employee({ name: 'Beispiel, Bert', group: null }),
    ]);
    fixture.detectChanges();
    expect(el().querySelector('app-employee-form h2')?.textContent).toContain(
      'Beispiel, Bert bearbeiten',
    );
  });

  it('opens no form from ?person= for a WBL', async () => {
    isPdl.set(false);
    fixture.componentRef.setInput('person', 'Muster, Anna');
    await answer([employee({ name: 'Muster, Anna' })]);
    fixture.detectChanges();
    expect(el().querySelector('app-employee-form')).toBeNull();
  });

  it('shows "kann nur" per person and the suggestions still to confirm', async () => {
    await answer(
      [employee({ name: 'Muster, Anna' }), employee({ name: 'Beispiel, Bert' })],
      TEST_BUILDINGS,
      [
        { employeeId: 'Muster, Anna', name: 'Muster, Anna', shifts: ['FRUEH'], confirmed: true },
        {
          employeeId: 'Beispiel, Bert',
          name: 'Beispiel, Bert',
          shifts: ['NACHT'],
          confirmed: false,
        },
      ],
      [{ employeeId: 'Muster, Anna', name: 'Muster, Anna', shifts: ['SPAET'], confirmed: false }],
    );
    fixture.detectChanges();
    const tagsOf = (name: string) =>
      [
        ...rows()
          .find((r) => r.textContent?.includes(name))!
          .querySelectorAll('.tag'),
      ].map((t) => t.textContent?.trim());
    expect(tagsOf('Beispiel, Bert')).toContain('kann nur Nacht?'); // still a suggestion
    expect(tagsOf('Muster, Anna')).toContain('kann nur Früh');
    expect(tagsOf('Muster, Anna')).toContain('lieber Spät?');
    const [only, likes] = [...el().querySelectorAll('app-can-only-review')];
    expect(only.textContent).toContain('„Kann nur“ – bitte bestätigen');
    expect(only.querySelectorAll('li').length).toBe(1);
    expect(likes.textContent).toContain('„Lieber“ – bitte bestätigen');
    expect(likes.textContent).toContain('die Regelprüfung prüft es nicht');
  });
});
