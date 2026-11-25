import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { TEST_SETTINGS, provideTestSettings } from '../testing/test-settings';
import { todayIso } from './shift-code';
import { shiftCode } from '../testing/test-shift-codes';
import { signal } from '@angular/core';
import { CurrentUser } from '../auth/current-user';
import { ShiftCodesPage } from './shift-codes-page';

describe('ShiftCodesPage', () => {
  let fixture: ComponentFixture<ShiftCodesPage>;
  let httpMock: HttpTestingController;
  const url = `${TEST_SETTINGS.apiUrl}/shift-codes`;
  const el = () => fixture.nativeElement as HTMLElement;

  const isPdl = signal(true);

  beforeEach(async () => {
    isPdl.set(true);
    await TestBed.configureTestingModule({
      imports: [ShiftCodesPage],
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        provideTestSettings(),
        { provide: CurrentUser, useValue: { isPdl } },
      ],
    }).compileComponents();
    httpMock = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(ShiftCodesPage);
    fixture.detectChanges(); // starts the request
  });

  afterEach(() => httpMock.verify());

  it("asks for today's legend and shows the codes grouped by category", async () => {
    const req = httpMock.expectOne((r) => r.url === url);
    expect(req.request.params.get('date')).toBe(todayIso());
    req.flush([
      shiftCode({
        code: 'S',
        label: 'Spätdienst',
        category: 'SPAET',
        start: '13:35:00',
        end: '20:45:00',
        hours: '6.67',
      }),
      shiftCode({
        code: 'NFK',
        label: 'Nacht Fachkraft',
        category: 'NACHT',
        start: '20:45:00',
        end: '06:45:00',
        breakMinutes: 45,
        hours: '10.00',
      }),
      shiftCode({
        code: 'GD',
        label: 'Geteilter Dienst',
        category: 'GETEILT',
        start: '06:45:00',
        end: '10:45:00',
        start2: '15:00:00',
        end2: '20:45:00',
        breakMinutes: null,
        hours: '9.75',
      }),
      shiftCode({
        code: 'UR',
        label: 'Urlaub (GW)',
        category: 'ABWESEND',
        start: '08:00:00',
        end: '08:00:00',
        breakMinutes: null,
        hours: null,
        locked: true,
        countsForCare: false,
        allowedQualifications: null,
        allBuildings: false,
        missingSetup: ['ALLOWED_QUALIFICATIONS', 'BUILDING'],
        needsSetup: true,
      }),
    ]);
    await fixture.whenStable();

    const groups = [...el().querySelectorAll('.group h2')].map((h) =>
      h.textContent?.replace(/\s+/g, ' ').trim(),
    );
    expect(groups).toEqual([
      'Spätdienst 1',
      'Nachtdienst 1',
      'Geteilter Dienst 1',
      'Abwesenheit 1',
    ]);

    const [s, nfk, gd, ur] = [...el().querySelectorAll('app-shift-code-row')];
    expect(s.querySelector('.hours')?.textContent?.trim()).toBe('6,67 h'); // as written
    expect(nfk.querySelectorAll('.seg').length).toBe(2); // night: evening + morning
    expect(nfk.textContent).toContain('45 Min. Pause');
    expect(gd.querySelector('.time')?.textContent).toContain('06:45 – 10:45 · 15:00 – 20:45');
    expect(gd.querySelectorAll('.seg').length).toBe(2); // split shift: two ranges
    expect(gd.textContent).not.toContain('Pause'); // legend shows no break
    expect(ur.querySelector('.time')).toBeNull(); // MediFox 08:00–08:00 = no time range: not shown
    expect(ur.querySelectorAll('.seg').length).toBe(0);
    expect(ur.querySelector('.hours')?.textContent?.trim()).toBe('–'); // no hours in the legend
    expect(ur.querySelector('.setup')?.textContent).toContain('Qualifikationen, Station');
    expect(el().querySelector('.setup-hint')?.textContent).toContain('1 Code');
  });

  it('asks for retired codes too when the switch is on, and shows them dimmed', async () => {
    httpMock.expectOne((r) => r.url === url).flush([]);
    await fixture.whenStable();

    const toggle = el().querySelector<HTMLInputElement>('.switch input')!;
    toggle.checked = true;
    toggle.dispatchEvent(new Event('change'));
    fixture.detectChanges();

    const req = httpMock.expectOne((r) => r.url === url);
    expect(req.request.params.get('includeRetired')).toBe('true');
    req.flush([shiftCode({ code: 'F8', active: false })]);
    await fixture.whenStable();
    const row = el().querySelector('app-shift-code-row')!;
    expect(row.classList).toContain('retired');
    expect(row.textContent).toContain('ausgemustert');
  });

  it('loads the legend of another date when the date changes', async () => {
    httpMock.expectOne((r) => r.url === url).flush([]);
    await fixture.whenStable();

    const input = el().querySelector<HTMLInputElement>('input[type="date"]')!;
    input.value = '2027-03-01';
    input.dispatchEvent(new Event('change'));
    fixture.detectChanges();

    const req = httpMock.expectOne((r) => r.url === url);
    expect(req.request.params.get('date')).toBe('2027-03-01');
    req.flush([]);
    await fixture.whenStable();
    expect(el().querySelector('.state-title')?.textContent).toContain('Keine Schichtcodes');
  });

  it('shows an error with a retry button when the backend fails', async () => {
    httpMock
      .expectOne((r) => r.url === url)
      .flush('kaputt', { status: 500, statusText: 'Server Error' });
    await fixture.whenStable();
    expect(el().querySelector('[role="alert"]')?.textContent).toContain(
      'konnten nicht geladen werden',
    );

    el().querySelector<HTMLButtonElement>('[role="alert"] button')!.click();
    fixture.detectChanges();
    httpMock.expectOne((r) => r.url === url).flush([]);
    await fixture.whenStable();
  });

  it('lets the PDL add and edit codes', async () => {
    httpMock.expectOne((r) => r.url === url).flush([shiftCode({ code: 'F6' })]);
    await fixture.whenStable();
    expect(el().textContent).toContain('Neuer Code');
    expect(el().querySelector('app-shift-code-row .edit')).not.toBeNull();

    el().querySelector<HTMLButtonElement>('app-shift-code-row .edit')!.click();
    fixture.detectChanges();
    await fixture.whenStable();
    expect(el().querySelector('app-shift-code-form h2')?.textContent).toContain(
      'Code F6 bearbeiten',
    );
  });

  it('shows other roles the legend only, without edit buttons', async () => {
    isPdl.set(false);
    httpMock.expectOne((r) => r.url === url).flush([shiftCode({ code: 'F6' })]);
    await fixture.whenStable();
    expect(el().textContent).not.toContain('Neuer Code');
    expect(el().querySelector('app-shift-code-row .edit')).toBeNull();
  });
});
