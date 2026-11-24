import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { TEST_SETTINGS, provideTestSettings } from '../testing/test-settings';
import { todayIso } from './shift-code';
import { shiftCode } from '../testing/test-shift-codes';
import { ShiftCodesPage } from './shift-codes-page';

describe('ShiftCodesPage', () => {
  let fixture: ComponentFixture<ShiftCodesPage>;
  let httpMock: HttpTestingController;
  const url = `${TEST_SETTINGS.apiUrl}/shift-codes`;
  const el = () => fixture.nativeElement as HTMLElement;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [ShiftCodesPage],
      providers: [provideHttpClient(), provideHttpClientTesting(), provideTestSettings()],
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
      shiftCode({ code: 'F6', label: 'Frühdienst' }),
      shiftCode({ code: 'N', label: 'Nachtdienst', category: 'NACHT', start: '20:45:00', end: '06:45:00', hours: 10 }),
      shiftCode({ code: 'UR', label: 'Urlaub', category: 'ABWESEND', start: null, end: null, hours: null, locked: true }),
    ]);
    await fixture.whenStable();

    const groups = [...el().querySelectorAll('.group h2')].map((h) => h.textContent?.replace(/\s+/g, ' ').trim());
    expect(groups).toEqual(['Frühdienst 1', 'Nachtdienst 1', 'Abwesenheit 1']);

    const rows = el().querySelectorAll('app-shift-code-row');
    expect(rows[0].querySelector('.time')?.textContent).toContain('06:15 – 13:45');
    expect(rows[0].querySelector('.hours')?.textContent?.trim()).toBe('7,00 h');
    expect(rows[1].querySelectorAll('.seg').length).toBe(2); // night shift: two pieces
    expect(rows[2].querySelector('.hours')?.textContent?.trim()).toBe('Soll');
    expect(rows[2].querySelector('.locked')).not.toBeNull();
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
    httpMock.expectOne((r) => r.url === url).flush('kaputt', { status: 500, statusText: 'Server Error' });
    await fixture.whenStable();
    expect(el().querySelector('[role="alert"]')?.textContent).toContain('konnten nicht geladen werden');

    el().querySelector<HTMLButtonElement>('[role="alert"] button')!.click();
    fixture.detectChanges();
    httpMock.expectOne((r) => r.url === url).flush([]);
    await fixture.whenStable();
  });
});
