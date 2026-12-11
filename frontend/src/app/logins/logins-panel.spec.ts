import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { TEST_SETTINGS, provideTestSettings } from '../testing/test-settings';
import { Login, LoginsPanel } from './logins-panel';

describe('LoginsPanel', () => {
  let fixture: ComponentFixture<LoginsPanel>;
  let http: HttpTestingController;
  const url = `${TEST_SETTINGS.apiUrl}/logins`;
  const el = () => fixture.nativeElement as HTMLElement;
  const settle = () => new Promise((r) => setTimeout(r));
  const LOGINS: Login[] = [
    { id: 'u1', displayName: 'Petra PDL', role: 'PDL', canEditPlan: true, own: true },
    { id: 'u2', displayName: 'Wanda Weber', role: 'WBL', canEditPlan: false, own: false },
    { id: 'u3', displayName: null, role: 'MITARBEITER', canEditPlan: false, own: false },
  ];

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [LoginsPanel],
      providers: [provideHttpClient(), provideHttpClientTesting(), provideTestSettings()],
    }).compileComponents();
    http = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(LoginsPanel);
    fixture.detectChanges();
    http.expectOne(url).flush(LOGINS);
    await settle();
    fixture.detectChanges();
  });
  afterEach(() => http.verify());

  it('lists the logins; only WBL logins get the switch', () => {
    const rows = [...el().querySelectorAll('li')].map((li) =>
      [...li.children].map((c) => c.textContent?.replace(/\s+/g, ' ').trim()).join(' | '),
    );
    expect(rows).toEqual([
      'Petra PDL (Sie) | PDL | bearbeitet immer',
      'Wanda Weber | Wohnbereichsleitung | Plan bearbeiten',
      'noch nie angemeldet | Mitarbeiter/in | sieht keine Pläne',
    ]);
    expect(el().querySelectorAll('input[type=checkbox]').length).toBe(1);
  });

  it('gives "Plan bearbeiten" and reloads; a refusal is shown and the box goes back', async () => {
    const box = el().querySelector<HTMLInputElement>('input[type=checkbox]')!;
    box.click();
    const req = http.expectOne({ method: 'PUT', url: `${url}/u2/plan-permission` });
    expect(req.request.body).toEqual({ canEditPlan: true });
    req.flush({ ...LOGINS[1], canEditPlan: true });
    await settle();
    http.expectOne(url).flush(LOGINS.map((l) => (l.id === 'u2' ? { ...l, canEditPlan: true } : l)));
    await settle();
    fixture.detectChanges();
    expect(el().querySelector<HTMLInputElement>('input[type=checkbox]')!.checked).toBe(true);

    const again = el().querySelector<HTMLInputElement>('input[type=checkbox]')!;
    again.click();
    http
      .expectOne(`${url}/u2/plan-permission`)
      .flush({ detail: 'Login nicht gefunden' }, { status: 404, statusText: 'Not Found' });
    await settle();
    fixture.detectChanges();
    expect(again.checked).toBe(true);
    expect(el().querySelector('.server-error')?.textContent).toContain('Login nicht gefunden');
  });
});
