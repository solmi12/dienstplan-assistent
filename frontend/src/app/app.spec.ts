import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { App } from './app';
import { routes } from './app.routes';
import { Auth } from './auth/auth';
import { TEST_SETTINGS, provideTestSettings } from './testing/test-settings';

describe('App', () => {
  const auth = { logout: vi.fn(() => Promise.resolve()) };

  beforeEach(async () => {
    auth.logout.mockClear();
    await TestBed.configureTestingModule({
      imports: [App],
      providers: [
        provideRouter(routes),
        provideHttpClient(),
        provideHttpClientTesting(),
        provideTestSettings(),
        { provide: Auth, useValue: auth },
      ],
    }).compileComponents();
  });

  const PAULA = {
    username: 'pdl.test',
    name: 'Paula Test',
    email: null,
    roles: ['PDL'],
    home: { id: 'h1', name: 'Haus Test' },
  };

  /** Creates the app, answers its GET /api/me with the given user, and waits until everything is rendered. */
  async function render(me: object = PAULA) {
    const fixture = TestBed.createComponent(App);
    fixture.detectChanges(); // starts the /api/me request
    TestBed.inject(HttpTestingController).expectOne(`${TEST_SETTINGS.apiUrl}/me`).flush(me);
    await fixture.whenStable();
    return fixture;
  }

  it('shows no "Entwicklungsversion" chip without environment "dev" (a home\'s installation)', async () => {
    const el = (await render()).nativeElement as HTMLElement;
    expect(el.querySelector('.env-chip')).toBeNull();
  });

  it('shows the Admin only the overview and "Häuser" (no home, the home pages would answer 403)', async () => {
    const admin = { ...PAULA, roles: ['ADMIN'], home: null };
    const el = (await render(admin)).nativeElement as HTMLElement;
    const links = [...el.querySelectorAll('.side-nav a')].map((a) => a.getAttribute('href'));
    expect(links).toEqual(['/', '/admin']);
  });

  it('shows a login without a home only the overview', async () => {
    const el = (await render({ ...PAULA, home: null })).nativeElement as HTMLElement;
    const links = [...el.querySelectorAll('.side-nav a')].map((a) => a.getAttribute('href'));
    expect(links).toEqual(['/']);
  });

  it('should show the app name', async () => {
    const el = (await render()).nativeElement as HTMLElement;
    expect(el.querySelector('.brand-name')?.textContent).toContain('Dienstplan-Assistent');
  });

  it('should link to the overview and every feature in the sidebar', async () => {
    const el = (await render()).nativeElement as HTMLElement;
    const links = [...el.querySelectorAll('.side-nav a')].map((a) => a.getAttribute('href'));
    expect(links).toEqual([
      '/',
      '/ersatz',
      '/regeln',
      '/dienstplan',
      '/import',
      '/mitarbeitende',
      '/schichtcodes',
    ]);
  });

  it('should show the import only to the PDL', async () => {
    const el = (await render({ ...PAULA, roles: ['WBL'] })).nativeElement as HTMLElement;
    const links = [...el.querySelectorAll('.side-nav a')].map((a) => a.getAttribute('href'));
    expect(links).not.toContain('/import');
    expect(links).toContain('/mitarbeitende');
  });

  it('should hide the staff list from a Mitarbeiter (backend answers 403 there)', async () => {
    const el = (await render({ ...PAULA, roles: ['MITARBEITER'] })).nativeElement as HTMLElement;
    const links = [...el.querySelectorAll('.side-nav a')].map((a) => a.getAttribute('href'));
    expect(links).not.toContain('/mitarbeitende');
  });

  it('should show the logged-in user from /api/me', async () => {
    const fixture = await render();
    const card = (fixture.nativeElement as HTMLElement).querySelector('.user-card')!;
    expect(card.querySelector('.user-name')?.textContent).toContain('Paula Test');
    expect(card.querySelector('.user-role')?.textContent).toContain('Pflegedienstleitung');
    expect(card.querySelector('.avatar')?.textContent).toContain('PT');
  });

  it('should log out when the logout button is clicked', async () => {
    const fixture = await render();
    const button = (fixture.nativeElement as HTMLElement).querySelector<HTMLButtonElement>(
      '.user-card button[aria-label="Abmelden"]',
    )!;
    button.click();
    expect(auth.logout).toHaveBeenCalledOnce();
  });
});
