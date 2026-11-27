import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { CurrentUser } from '../auth/current-user';
import { schedule } from '../testing/test-schedule';
import { TEST_SETTINGS, provideTestSettings } from '../testing/test-settings';
import { ReplacementPage } from './replacement-page';

describe('ReplacementPage', () => {
  let fixture: ComponentFixture<ReplacementPage>;
  let http: HttpTestingController;
  const api = TEST_SETTINGS.apiUrl;
  const el = () => fixture.nativeElement as HTMLElement;
  const isPdl = signal(true);
  const months = [
    {
      scheduleId: 's1',
      month: '2026-12',
      status: 'CHOSEN',
      createdAt: '2026-11-26T10:00:00Z',
      people: 2,
      entries: 3,
    },
    {
      scheduleId: 's0',
      month: '2026-11',
      status: 'CHOSEN',
      createdAt: '2026-11-25T10:00:00Z',
      people: 2,
      entries: 3,
    },
  ];

  beforeEach(() => {
    isPdl.set(true);
    TestBed.configureTestingModule({
      imports: [ReplacementPage],
      providers: [
        provideRouter([]),
        provideHttpClient(),
        provideHttpClientTesting(),
        provideTestSettings(),
        { provide: CurrentUser, useValue: { isPdl } },
      ],
    });
    http = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(ReplacementPage);
    fixture.detectChanges();
  });

  afterEach(() => http.verify());

  /** Lets the answer arrive and the effects run, then renders (whenStable would wait for the next request). */
  async function settle() {
    await new Promise((resolve) => setTimeout(resolve));
    fixture.detectChanges();
    await new Promise((resolve) => setTimeout(resolve));
    fixture.detectChanges();
  }

  async function load() {
    http.expectOne(`${api}/schedules`).flush(months);
    await settle();
    http.expectOne(`${api}/schedules/2026-12`).flush(schedule());
    await settle();
  }

  it('opens the newest month and shows the plan', async () => {
    await load();
    expect((el().querySelector('select') as HTMLSelectElement).value).toBe('2026-12');
    expect(el().querySelectorAll('app-month-grid tbody tr').length).toBe(2);
    expect([...el().querySelectorAll('.chips .chip')].map((c) => c.textContent?.trim())).toEqual([
      'Alle',
      'AB',
      'NB',
    ]);
  });

  it('filters by station and loads another month', async () => {
    await load();
    (el().querySelectorAll('.chips .chip')[2] as HTMLButtonElement).click();
    fixture.detectChanges();
    expect(el().querySelectorAll('app-month-grid tbody tr').length).toBe(1);
    const select = el().querySelector('select') as HTMLSelectElement;
    select.value = '2026-11';
    select.dispatchEvent(new Event('change'));
    fixture.detectChanges();
    http.expectOne(`${api}/schedules/2026-11`).flush(schedule({ month: '2026-11' }));
    await settle();
  });

  it('shows the clicked shift and searches a replacement for that day (nothing saved)', async () => {
    await load();
    (el().querySelector('button.cell-btn') as HTMLButtonElement).click();
    fixture.detectChanges();
    const panel = el().querySelector('.panel')!;
    expect(panel.textContent).toContain('Muster, Anna');
    expect(panel.textContent).toContain('Di 1.12.');
    expect(panel.textContent?.replace(/\s+/g, ' ')).toContain('F6 Frühdienst · 06:15–13:45 · AB');
    (panel.querySelector('app-replacement-search .btn.primary') as HTMLButtonElement).click();
    const req = http.expectOne(`${api}/replacements`);
    expect(req.request.method).toBe('POST');
    expect(req.request.body).toEqual({ absentEmployeeId: 'e1', dates: ['2026-12-01'] });
    req.flush({ results: [] });
    await settle();
    expect(panel.textContent).toContain('Übernehmen kommt mit der Planansicht');
  });

  it('lets a WBL search too (everyone acts as PDL for now)', async () => {
    isPdl.set(false);
    await load();
    (el().querySelector('button.cell-btn') as HTMLButtonElement).click();
    fixture.detectChanges();
    expect(el().querySelector('.panel app-replacement-search .btn.primary')).not.toBeNull();
  });

  it('says when nothing is imported yet, and shows the backend text for a missing month', async () => {
    http.expectOne(`${api}/schedules`).flush([]);
    await settle();
    expect(el().textContent).toContain('Noch kein Dienstplan importiert');
    expect(el().querySelector('a')?.getAttribute('href')).toBe('/import');
  });

  it('shows the German text of a 404', async () => {
    http.expectOne(`${api}/schedules`).flush(months);
    await settle();
    http
      .expectOne(`${api}/schedules/2026-12`)
      .flush(
        { detail: 'Für Dezember 2026 gibt es keinen Plan' },
        { status: 404, statusText: 'Not Found' },
      );
    await settle();
    expect(el().querySelector('.state')?.textContent).toContain(
      'Für Dezember 2026 gibt es keinen Plan',
    );
  });
});
