import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { CurrentUser } from '../auth/current-user';
import { TEST_SETTINGS, provideTestSettings } from '../testing/test-settings';
import { AdminPage } from './admin-page';

describe('AdminPage', () => {
  let fixture: ComponentFixture<AdminPage>;
  let http: HttpTestingController;
  const url = `${TEST_SETTINGS.apiUrl}/admin/homes`;
  const el = () => fixture.nativeElement as HTMLElement;
  const isAdmin = signal(true);
  const ID = 'd0000000-0000-0000-0000-000000000009';
  const HOMES = [
    {
      id: 'h1',
      name: 'Haus Test',
      address: 'Teststraße 1',
      createdAt: '2026-12-10T10:00:00Z',
      users: 1,
    },
    { id: 'h2', name: 'Haus Zwei', address: null, createdAt: '2026-12-10T11:00:00Z', users: 3 },
  ];

  beforeEach(() => {
    isAdmin.set(true);
    TestBed.configureTestingModule({
      imports: [AdminPage],
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        provideTestSettings(),
        { provide: CurrentUser, useValue: { isAdmin } },
      ],
    });
    http = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(AdminPage);
    fixture.detectChanges();
  });

  afterEach(() => http.verify());

  async function settle() {
    await new Promise((resolve) => setTimeout(resolve));
    fixture.detectChanges();
    await new Promise((resolve) => setTimeout(resolve));
    fixture.detectChanges();
  }
  async function load(homes = HOMES) {
    http.expectOne(url).flush(homes);
    await settle();
  }
  const button = (text: string) =>
    [...el().querySelectorAll<HTMLButtonElement>('button')].find(
      (b) => b.textContent?.trim() === text,
    );
  function type(name: string, value: string, root: ParentNode = el()) {
    const input = root.querySelector<HTMLInputElement>(`input[name="${name}"]`)!;
    input.value = value;
    input.dispatchEvent(new Event('input'));
    fixture.detectChanges();
  }

  it('lists the homes with address, date and number of logins', async () => {
    await load();
    const homes = [...el().querySelectorAll('.home')];
    expect(homes.map((h) => h.querySelector('.home-name')?.textContent)).toEqual([
      'Haus Test',
      'Haus Zwei',
    ]);
    expect(homes[0].querySelector('.home-sub')?.textContent?.replace(/\s+/g, ' ')).toContain(
      'Teststraße 1 · seit',
    );
    expect(homes[0].querySelector('.home-sub')?.textContent).toContain('1 Login');
    expect(homes[1].querySelector('.home-sub')?.textContent).toContain('3 Logins');
  });

  it('says when there is no home yet', async () => {
    await load([]);
    expect(el().textContent).toContain('Noch kein Haus angelegt.');
  });

  it('checks the form before sending: name and PDL id next to the fields', async () => {
    await load();
    type('pdlKeycloakId', 'pdl.test');
    button('Haus anlegen')!.click();
    fixture.detectChanges();
    expect([...el().querySelectorAll('.panel .field-error')].map((e) => e.textContent)).toEqual([
      'Name des Hauses fehlt',
      'Das ist keine Benutzer-ID aus Keycloak (Form 8-4-4-4-12 Zeichen)',
    ]);
    http.expectNone(url, 'nothing sent');
  });

  it('creates a home with its PDL, clears the form and reloads the list', async () => {
    await load();
    type('name', ' Haus Neu ');
    type('pdlKeycloakId', ID);
    button('Haus anlegen')!.click();
    const req = http.expectOne((r) => r.method === 'POST' && r.url === url);
    expect(req.request.body).toEqual({ name: 'Haus Neu', address: null, pdlKeycloakId: ID });
    req.flush(
      { homeId: 'h3', userId: 'u3', keycloakId: ID, role: 'PDL' },
      { status: 201, statusText: 'Created' },
    );
    await settle();
    http.expectOne(url).flush([...HOMES, { ...HOMES[1], id: 'h3', name: 'Haus Neu', users: 1 }]);
    await settle();
    expect(el().querySelectorAll('.home')).toHaveLength(3);
    expect(el().querySelector<HTMLInputElement>('input[name="name"]')!.value).toBe('');
    expect(el().querySelector('.toast')?.textContent).toBe(
      'Haus „Haus Neu“ angelegt, PDL verknüpft',
    );
  });

  it('shows a login that already has a home (409) under the form', async () => {
    await load();
    type('name', 'Haus Neu');
    type('pdlKeycloakId', ID);
    button('Haus anlegen')!.click();
    http
      .expectOne((r) => r.method === 'POST')
      .flush(
        { detail: 'Dieser Login gehört schon zu einem Haus' },
        { status: 409, statusText: 'Conflict' },
      );
    await settle();
    expect(el().querySelector('.panel .error')?.textContent).toBe(
      'Dieser Login gehört schon zu einem Haus',
    );
  });

  it('links one more login to a home with its role; a backend field problem is shown at the field', async () => {
    await load();
    el().querySelectorAll<HTMLButtonElement>('.home button')[1].click();
    fixture.detectChanges();
    const home = el().querySelectorAll('.home')[1];
    expect(home.querySelector('form.link')).toBeTruthy();
    expect(el().querySelectorAll('form.link')).toHaveLength(1);
    type('keycloakId', ID, home);
    const role = home.querySelector<HTMLSelectElement>('select[name="role"]')!;
    role.value = 'MITARBEITER';
    role.dispatchEvent(new Event('change'));
    button('Hinzufügen')!.click();
    let req = http.expectOne((r) => r.method === 'POST' && r.url === `${url}/h2/users`);
    expect(req.request.body).toEqual({ keycloakId: ID, role: 'MITARBEITER' });
    req.flush(
      {
        detail: 'x',
        errors: [{ field: 'role', message: 'Rolle bitte PDL, WBL oder MITARBEITER' }],
      },
      { status: 400, statusText: 'Bad Request' },
    );
    await settle();
    expect(home.querySelector('.field-error')?.textContent).toBe(
      'Rolle bitte PDL, WBL oder MITARBEITER',
    );

    button('Hinzufügen')!.click();
    req = http.expectOne((r) => r.method === 'POST' && r.url === `${url}/h2/users`);
    req.flush({ homeId: 'h2', userId: 'u4', keycloakId: ID, role: 'MITARBEITER' });
    await settle();
    http.expectOne(url).flush(HOMES);
    await settle();
    expect(el().querySelector('form.link')).toBeNull();
    expect(el().querySelector('.toast')?.textContent).toBe(
      'Haus Zwei: Login als Mitarbeiter/in hinzugefügt',
    );
  });

  it('closes the login form with "Abbrechen"', async () => {
    await load();
    el().querySelector<HTMLButtonElement>('.home button')!.click();
    fixture.detectChanges();
    button('Abbrechen')!.click();
    fixture.detectChanges();
    expect(el().querySelector('form.link')).toBeNull();
  });

  it('refuses everyone but the Admin', async () => {
    http.expectOne(url).flush({}, { status: 403, statusText: 'Forbidden' });
    isAdmin.set(false);
    await settle();
    expect(el().querySelector('.state-title')?.textContent).toBe('Keine Berechtigung');
    expect(el().querySelector('form')).toBeNull();
  });
});
