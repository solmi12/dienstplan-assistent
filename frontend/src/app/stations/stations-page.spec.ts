import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { CurrentUser } from '../auth/current-user';
import { TEST_SETTINGS, provideTestSettings } from '../testing/test-settings';
import { station } from '../testing/test-employees';
import { StationsPage } from './stations-page';

describe('StationsPage', () => {
  let fixture: ComponentFixture<StationsPage>;
  let httpMock: HttpTestingController;
  const url = `${TEST_SETTINGS.apiUrl}/buildings`;
  const el = () => fixture.nativeElement as HTMLElement;
  const rows = () => [...el().querySelectorAll('.row')] as HTMLElement[];
  const isPdl = signal(true);

  beforeEach(async () => {
    isPdl.set(true);
    await TestBed.configureTestingModule({
      imports: [StationsPage],
      providers: [
        provideRouter([]),
        provideHttpClient(),
        provideHttpClientTesting(),
        provideTestSettings(),
        { provide: CurrentUser, useValue: { isPdl } },
      ],
    }).compileComponents();
    httpMock = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(StationsPage);
    fixture.detectChanges();
  });

  afterEach(() => httpMock.verify());

  async function answer(list: object[]) {
    httpMock.expectOne((r) => r.url === url).flush(list);
    await fixture.whenStable();
  }

  it('lists stations and links "Besetzung fehlt" to the staffing page', async () => {
    await answer([station({ id: 'b1', code: 'AB', name: 'Altbau' }), station({ id: 'b2', code: 'NB', name: 'Neubau', staffingMissing: true })]);
    expect(rows().map((r) => r.querySelector('.chip')?.textContent)).toEqual(['AB', 'NB']);
    expect(rows()[0].querySelector('.tag.setup')).toBeNull();
    const link = rows()[1].querySelector('a.tag.setup')!;
    expect(link.textContent).toContain('Besetzung fehlt');
    expect(link.getAttribute('href')).toBe('/regeln/besetzung');
    expect(el().querySelector('.setup-hint')?.textContent).toContain('1 Station');
  });

  it('asks for inactive stations only when the switch is on', async () => {
    await answer([station({})]);
    const toggle = el().querySelector('.switch input') as HTMLInputElement;
    toggle.checked = true;
    toggle.dispatchEvent(new Event('change'));
    fixture.detectChanges();
    const req = httpMock.expectOne((r) => r.url === url);
    expect(req.request.params.get('includeInactive')).toBe('true');
    req.flush([station({ active: false, staffingMissing: true })]);
    await fixture.whenStable();
    expect(rows()[0].classList).toContain('off');
    expect(rows()[0].textContent).toContain('inaktiv');
    expect(rows()[0].textContent).not.toContain('Besetzung fehlt'); // only for active stations
    expect(el().querySelector('.setup-hint')).toBeNull();
  });

  it('lets the PDL add and edit stations', async () => {
    await answer([station({})]);
    expect(el().textContent).toContain('Neue Station');
    (el().querySelector('.row .edit') as HTMLButtonElement).click();
    await fixture.whenStable();
    expect(el().querySelector('app-station-form h2')?.textContent).toContain('Station TS bearbeiten');
  });

  it('shows no edit buttons to a WBL', async () => {
    isPdl.set(false);
    await answer([station({})]);
    expect(el().querySelector('.row .edit')).toBeNull();
    expect(el().textContent).not.toContain('Neue Station');
  });
});
