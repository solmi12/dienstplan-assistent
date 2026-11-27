import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { candidate, replacementResult } from '../testing/test-replacement';
import { entry, schedule, schedulePerson } from '../testing/test-schedule';
import { TEST_SETTINGS, provideTestSettings } from '../testing/test-settings';
import { ReplacementSearch } from './replacement-search';

describe('ReplacementSearch', () => {
  let fixture: ComponentFixture<ReplacementSearch>;
  let http: HttpTestingController;
  const url = `${TEST_SETTINGS.apiUrl}/replacements`;
  const el = () => fixture.nativeElement as HTMLElement;
  const settle = () => new Promise((r) => setTimeout(r));

  /** Muster, Anna (e1) with two care shifts: 1.12. and 3.12. */
  const month = schedule({
    people: [schedulePerson({ entries: [entry({}), entry({ date: '2026-12-03' })] })],
  });

  beforeEach(async () => {
    TestBed.configureTestingModule({
      imports: [ReplacementSearch],
      providers: [provideHttpClient(), provideHttpClientTesting(), provideTestSettings()],
    });
    http = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(ReplacementSearch);
    fixture.componentRef.setInput('schedule', month);
    fixture.componentRef.setInput('employeeId', 'e1');
    fixture.componentRef.setInput('date', '2026-12-01');
    fixture.detectChanges();
    await fixture.whenStable();
  });

  afterEach(() => http.verify());

  const search = () => (el().querySelector('.go .btn.primary') as HTMLButtonElement).click();
  const dayBox = (i: number) => el().querySelectorAll<HTMLInputElement>('.day input')[i];

  async function answer(body: object, status = 200) {
    const req = http.expectOne({ method: 'POST', url });
    if (status === 200) req.flush(body);
    else req.flush(body, { status, statusText: 'Error' });
    await settle();
    fixture.detectChanges();
    return req;
  }

  it('sends the picked day plus added days and shows one block per day', async () => {
    dayBox(1).click(); // add 3.12.
    fixture.detectChanges();
    search();
    const req = http.expectOne({ method: 'POST', url });
    expect(req.request.body).toEqual({ absentEmployeeId: 'e1', dates: ['2026-12-01', '2026-12-03'] });
    req.flush({
      results: [
        replacementResult({ candidates: [candidate({})] }),
        replacementResult({ date: '2026-12-03', shift: null, note: 'Kein Dienst eingetragen' }),
      ],
    });
    await settle();
    fixture.detectChanges();
    expect(el().querySelectorAll('app-replacement-result')).toHaveLength(2);
    expect(el().querySelector('.day-note')?.textContent).toContain('Kein Dienst eingetragen');
  });

  it('shows a day error ("dates[i]") at that day', async () => {
    dayBox(1).click();
    fixture.detectChanges();
    search();
    await answer(
      {
        detail: 'Tag 2: Testtext Tag',
        errors: [{ field: 'dates[1]', message: 'Testtext Tag' }],
      },
      400,
    );
    expect(el().querySelector('.errors')?.textContent).toContain('Do 3.12.: Testtext Tag');
    expect(dayBox(1).getAttribute('aria-invalid')).toBe('true');
    expect(dayBox(0).getAttribute('aria-invalid')).toBe('false');
    expect(el().querySelector('app-replacement-result')).toBeNull();
  });

  it('shows person and day-list errors at the selection', async () => {
    search();
    await answer(
      {
        detail: 'Mitarbeiter nicht gefunden',
        errors: [{ field: 'absentEmployeeId', message: 'Mitarbeiter nicht gefunden' }],
      },
      400,
    );
    expect(el().querySelector('.errors')?.textContent?.trim()).toBe('Mitarbeiter nicht gefunden');
  });

  it('starts fresh when another shift is picked', async () => {
    search();
    await answer({ detail: 'x', errors: [{ field: 'dates', message: 'Mindestens ein Tag' }] }, 400);
    fixture.componentRef.setInput('date', '2026-12-03');
    fixture.detectChanges();
    await fixture.whenStable();
    expect(el().querySelector('.errors')).toBeNull();
  });
});
