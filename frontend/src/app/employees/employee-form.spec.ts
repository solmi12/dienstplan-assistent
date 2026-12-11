import { formatDate } from './employee';
import { todayIso } from '../shiftcodes/shift-code';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { TEST_SETTINGS, provideTestSettings } from '../testing/test-settings';
import { TEST_BUILDINGS, employee, station } from '../testing/test-employees';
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
    fixture.componentRef.setInput('buildings', [...TEST_BUILDINGS, station({ id: 'b9', code: 'ALT', name: 'Alte Station', active: false })]);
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
    type('activeFrom', '2027-01-01'); // starts later; "Aktiv bis" left empty = open
    click('Speichern');
    await settle();

    const req = httpMock.expectOne({ method: 'POST', url });
    expect(req.request.body).toEqual({
      name: 'Beispiel, Bert',
      title: 'Pflegehilfskraft',
      group: 'HELFER',
      homeBuildingId: 'b2',
      otherBuildingIds: [],
      contract: { name: 'Teilzeit', hours: '27.00', period: 'WOCHE', validFrom: '2026-12-01' },
      activeFrom: '2027-01-01',
      activeUntil: null,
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

  it("offers inactive stations only when they are the person's current one", async () => {
    await open(employee({ homeBuildingId: 'b9' }));
    const options = [...control<HTMLSelectElement>('building').options].map((o) => o.textContent?.trim());
    expect(options).toContain('Alte Station (ALT) – inaktiv');
  });

  describe('Arbeitet auch auf', () => {
    const otherLabels = () =>
      [...el().querySelectorAll('fieldset')]
        .find((f) => f.querySelector('legend')?.textContent?.includes('Arbeitet auch auf'))!
        .querySelectorAll('label.check');
    const tickOther = async (text: string) => {
      [...otherLabels()].find((l) => l.textContent?.includes(text))!.querySelector('input')!.click();
      await fixture.whenStable();
    };

    it('offers the active stations except the home station, and sends the chosen ones', async () => {
      await open(employee({ id: 'e1', homeBuildingId: 'b1', otherBuildingIds: [] }));
      expect([...otherLabels()].map((l) => l.textContent?.trim())).toEqual(['Neubau (NB)']);
      await tickOther('Neubau');
      click('Speichern');
      await settle();
      const req = httpMock.expectOne({ method: 'PUT', url: `${url}/e1` });
      expect(req.request.body.otherBuildingIds).toEqual(['b2']);
      req.flush(employee({}));
      await settle();
    });

    it('drops a station from the list when it becomes the home station', async () => {
      await open(employee({ id: 'e1', homeBuildingId: 'b1', otherBuildingIds: ['b2'] }));
      type('building', 'b2');
      await fixture.whenStable();
      expect([...otherLabels()].map((l) => l.textContent?.trim())).toEqual(['Altbau (AB)']);
      click('Speichern');
      await settle();
      const req = httpMock.expectOne({ method: 'PUT', url: `${url}/e1` });
      expect(req.request.body).toMatchObject({ homeBuildingId: 'b2', otherBuildingIds: [] });
      req.flush(employee({}));
      await settle();
    });

    it('sends [] when the PDL unticks all, and keeps a chosen inactive station visible', async () => {
      await open(employee({ id: 'e1', homeBuildingId: 'b1', otherBuildingIds: ['b9'] }));
      expect([...otherLabels()].map((l) => l.textContent?.trim())).toEqual(['Neubau (NB)', 'Alte Station (ALT) – inaktiv']);
      await tickOther('Alte Station');
      click('Speichern');
      await settle();
      const req = httpMock.expectOne({ method: 'PUT', url: `${url}/e1` });
      expect(req.request.body.otherBuildingIds).toEqual([]);
      req.flush(employee({}));
      await settle();
    });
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

  describe('existing person', () => {
    const anna = () =>
      employee({
        id: 'e1',
        name: 'Muster, Anna',
        contract: { id: 'c1', name: 'Vollzeit', hours: '40.00', period: 'WOCHE', validFrom: '2024-01-01', validTo: null },
      });

    it('shows the current contract and adds a new one from a date', async () => {
      await open(anna());
      expect(el().querySelector('.current')?.textContent).toContain('Vollzeit · 40,00 Std./Woche (seit 01.01.2024)');
      click('Neuer Vertrag ab …');
      await fixture.whenStable();
      type('contractName', 'Teilzeit');
      type('hours', '30,00');
      type('validFrom', '2027-01-01');
      fixture.detectChanges();
      expect(el().textContent).toContain('„Vollzeit“ endet am 31.12.2026');
      click('Vertrag speichern');
      await settle();

      const req = httpMock.expectOne({ method: 'POST', url: `${url}/e1/contracts` });
      expect(req.request.body).toEqual({ name: 'Teilzeit', hours: '30.00', period: 'WOCHE', validFrom: '2027-01-01' });
      req.flush(anna());
      await settle();
      expect(saved).toEqual(['Neuer Vertrag für Muster, Anna ab 01.01.2027 gespeichert']);
    });

    it('refuses a start before the current contract, without calling the backend', async () => {
      await open(anna());
      click('Neuer Vertrag ab …');
      await fixture.whenStable();
      type('contractName', 'Teilzeit');
      type('hours', '30');
      type('validFrom', '2023-06-01');
      click('Vertrag speichern');
      await settle();
      fixture.detectChanges();
      expect(errorText()).toEqual(['Muss nach dem 01.01.2024 liegen (Beginn des bisherigen Vertrags)']);
      httpMock.expectNone(`${url}/e1/contracts`);
    });

    it('shows the backend message when it refuses the contract', async () => {
      await open(anna());
      click('Neuer Vertrag ab …');
      await fixture.whenStable();
      type('contractName', 'Teilzeit');
      type('hours', '30');
      type('validFrom', '2027-01-01');
      click('Vertrag speichern');
      await settle();
      httpMock
        .expectOne(`${url}/e1/contracts`)
        .flush({ detail: 'Gültig ab muss nach 2027-02-01 liegen (Beginn des bisherigen Vertrags)' }, { status: 400, statusText: 'Bad Request' });
      await settle();
      fixture.detectChanges();
      expect(el().querySelector('.server-error')?.textContent).toContain('Gültig ab muss nach 2027-02-01');
      expect(saved).toEqual([]);
    });

    it('does not drop an open new contract when the person is saved', async () => {
      await open(anna());
      click('Neuer Vertrag ab …');
      await fixture.whenStable();
      click('Speichern');
      await settle();
      fixture.detectChanges();
      expect(el().querySelector('.server-error')?.textContent).toContain('neuen Vertrag zuerst speichern oder verwerfen');
      httpMock.expectNone(`${url}/e1`);
    });

    it('asks once more before deactivating', async () => {
      await open(anna());
      click('Deaktivieren');
      await fixture.whenStable();
      httpMock.expectNone(`${url}/e1/deactivate`);
      click('Wirklich deaktivieren?');
      await settle();
      httpMock.expectOne({ method: 'POST', url: `${url}/e1/deactivate` }).flush(anna());
      await settle();
      expect(saved).toEqual([`Muster, Anna deaktiviert (aktiv bis ${formatDate(todayIso())})`]);
    });

    it('activates an inactive person right away', async () => {
      await open(employee({ id: 'e2', name: 'Beispiel, Bert', active: false, activeUntil: '2020-12-31' }));
      expect(el().textContent).toContain('ausgeschieden am 31.12.2020');
      click('Wieder aktivieren');
      await settle();
      httpMock.expectOne({ method: 'POST', url: `${url}/e2/activate` }).flush(employee({}));
      await settle();
      expect(saved).toEqual(['Beispiel, Bert wieder aktiv']);
    });
  });

  describe('Anonymisieren', () => {
    it('is offered only to someone who has left, and asks once more', async () => {
      await open(employee({ id: 'e2', name: 'Beispiel, Bert', active: false, activeUntil: '2020-12-31' }));
      click('Anonymisieren');
      await settle();
      httpMock.expectNone(`${url}/e2/anonymize`);
      click('Wirklich anonymisieren? Nicht umkehrbar');
      await settle();
      httpMock.expectOne({ method: 'POST', url: `${url}/e2/anonymize` }).flush(employee({ name: 'Anonym 1', anonymized: true }));
      await settle();
      expect(saved).toEqual(['Beispiel, Bert anonymisiert']);
    });

    it('is not offered to an active person', async () => {
      await open(employee({ id: 'e1', name: 'Muster, Anna' }));
      expect(el().textContent).not.toContain('Anonymisieren');
    });

    it('shows an anonymous person read-only', async () => {
      await open(employee({ id: 'e3', name: 'Anonym 1', active: false, activeUntil: '2020-12-31', anonymized: true }));
      expect(el().textContent).toContain('Diese Person ist anonymisiert');
      const labels = [...el().querySelectorAll('footer button')].map((b) => b.textContent?.trim());
      expect(labels).toEqual(['Datenauskunft', 'Abbrechen']);
    });
  });

  describe('Datenauskunft', () => {
    let files: string[];
    beforeEach(() => {
      files = [];
      URL.createObjectURL = vi.fn(() => 'blob:test');
      URL.revokeObjectURL = vi.fn();
      vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(function (this: HTMLAnchorElement) {
        files.push(this.download);
      });
    });
    afterEach(() => vi.restoreAllMocks());

    it('is not offered for a new person', async () => {
      await open(null);
      expect(el().textContent).not.toContain('Datenauskunft');
    });

    it("downloads the person's data as a file named after the person and the day", async () => {
      await open(employee({ id: 'e1', name: 'Müller-Lüdenscheidt, Anna' }));
      click('Datenauskunft');
      await settle();
      const req = httpMock.expectOne({ method: 'GET', url: `${url}/e1/data-export` });
      expect(req.request.responseType).toBe('blob');
      req.flush(new Blob(['{}']));
      await settle();
      expect(files).toEqual([`Datenauskunft-Müller-Lüdenscheidt-Anna-${todayIso()}.json`]);
      expect(saved).toEqual([]);
    });

    it('shows the German text of a refusal', async () => {
      await open(employee({ id: 'e1', name: 'Muster, Anna' }));
      click('Datenauskunft');
      await settle();
      httpMock
        .expectOne(`${url}/e1/data-export`)
        .flush(new Blob([JSON.stringify({ detail: 'Mitarbeiter/in nicht gefunden' })]), { status: 404, statusText: 'Not Found' });
      await settle();
      await settle();
      fixture.detectChanges();
      expect(el().querySelector('.server-error')?.textContent).toContain('Mitarbeiter/in nicht gefunden');
    });
  });

  describe('Aktiv ab / bis', () => {
    const leaving = () => employee({ id: 'e1', name: 'Muster, Anna', activeFrom: '2024-01-01' });

    it('shows the dates and saves them with their own button (PUT active-dates)', async () => {
      await open(leaving());
      expect(control<HTMLInputElement>('activeFrom').value).toBe('2024-01-01');
      expect(control<HTMLInputElement>('activeUntil').value).toBe('');
      expect([...el().querySelectorAll('button')].some((b) => b.textContent?.includes('Aktiv ab / bis speichern'))).toBe(false);
      type('activeUntil', '2099-03-31');
      fixture.detectChanges();
      click('Aktiv ab / bis speichern');
      await settle();
      const req = httpMock.expectOne({ method: 'PUT', url: `${url}/e1/active-dates` });
      expect(req.request.body).toEqual({ activeFrom: '2024-01-01', activeUntil: '2099-03-31' });
      req.flush(employee({ activeUntil: '2099-03-31' }));
      await settle();
      expect(saved).toEqual(['Muster, Anna: aktiv ab 01.01.2024 bis 31.03.2099 gespeichert']);
    });

    it('checks the dates first, and shows the backend message at the field', async () => {
      await open(leaving());
      type('activeUntil', '2023-12-31');
      fixture.detectChanges();
      click('Aktiv ab / bis speichern');
      await settle();
      fixture.detectChanges();
      httpMock.expectNone(`${url}/e1/active-dates`);
      expect(errorText()).toContain('Aktiv bis darf nicht vor Aktiv ab liegen');

      type('activeUntil', '2099-01-01');
      fixture.detectChanges();
      click('Aktiv ab / bis speichern');
      await settle();
      httpMock.expectOne({ method: 'PUT', url: `${url}/e1/active-dates` }).flush(
        { detail: 'Testtext', errors: [{ field: 'activeFrom', message: 'Testtext Aktiv ab' }] },
        { status: 400, statusText: 'Bad Request' },
      );
      await settle();
      fixture.detectChanges();
      expect(errorText()).toContain('Testtext Aktiv ab');
    });

    it('does not drop changed dates on "Speichern"; "Verwerfen" restores them', async () => {
      await open(leaving());
      type('activeFrom', '2025-01-01');
      fixture.detectChanges();
      click('Speichern');
      await settle();
      fixture.detectChanges();
      httpMock.expectNone({ method: 'PUT', url: `${url}/e1` });
      expect(el().querySelector('.server-error')?.textContent).toContain('zuerst speichern oder verwerfen');
      click('Verwerfen');
      fixture.detectChanges();
      expect(control<HTMLInputElement>('activeFrom').value).toBe('2024-01-01');
    });

    it('requires "Aktiv ab" for a new person', async () => {
      await open(null);
      type('name', 'Beispiel, Bert');
      type('activeFrom', '');
      click('Speichern');
      await settle();
      fixture.detectChanges();
      httpMock.expectNone({ method: 'POST', url });
      expect(errorText()).toContain('Aktiv ab fehlt');
    });

    it('offers neither "Deaktivieren" nor "Wieder aktivieren" to someone who starts later', async () => {
      await open(employee({ id: 'e3', active: false, activeFrom: '2099-02-01' }));
      expect(el().textContent).toContain('ab 01.02.2099');
      const labels = [...el().querySelectorAll('footer button')].map((b) => b.textContent?.trim());
      expect(labels).toEqual(['Speichern', 'Datenauskunft', 'Abbrechen']);
    });
  });
});
