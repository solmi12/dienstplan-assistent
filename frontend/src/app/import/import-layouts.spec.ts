import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { TEST_SETTINGS, provideTestSettings } from '../testing/test-settings';
import { Layout } from './import-layout';
import { ImportLayouts, SavedImportLayout, layoutSummary } from './import-layouts';

describe('ImportLayouts', () => {
  let fixture: ComponentFixture<ImportLayouts>;
  let httpMock: HttpTestingController;
  const url = `${TEST_SETTINGS.apiUrl}/import-layouts`;
  const el = () => fixture.nativeElement as HTMLElement;
  const layout: Layout = {
    sheet: null,
    dayHeaderRow: 3,
    firstDayColumn: 'D',
    weekdayRow: null,
    nameColumn: 'B',
    firstPersonRow: 4,
    lastPersonRow: null,
    rowsPerPerson: 1,
    title: null,
    contract: { column: 'C', row: 1 },
    soll: null,
    saldoVm: null,
    ist: null,
    saldo: null,
  };
  const saved = (o: Partial<SavedImportLayout>): SavedImportLayout => ({
    id: 'l1',
    name: 'Aufbau aus plan.xlsx',
    layout,
    valid: true,
    createdAt: '2026-12-01T09:00:00Z',
    lastUsedAt: '2026-12-03T09:00:00Z',
    ...o,
  });
  const button = (text: string) =>
    [...el().querySelectorAll('button')].find(
      (b) => b.textContent?.trim() === text,
    ) as HTMLButtonElement;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [ImportLayouts],
      providers: [provideHttpClient(), provideHttpClientTesting(), provideTestSettings()],
    }).compileComponents();
    httpMock = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(ImportLayouts);
    fixture.detectChanges();
  });

  afterEach(() => httpMock.verify());

  async function load(list: SavedImportLayout[]) {
    httpMock.expectOne(url).flush(list);
    await fixture.whenStable();
    fixture.detectChanges();
  }

  it('says where things are, in words', async () => {
    await load([]);
    expect(layoutSummary(layout)).toBe(
      'Namen in Spalte B ab Zeile 4 · Tag 1 in D3 · 1 Zeile pro Person',
    );
    expect(layoutSummary({ ...layout, rowsPerPerson: null, sheet: 'Plan' })).toContain(
      'Zeilen pro Person automatisch · Blatt „Plan“',
    );
    expect(layoutSummary({ ...layout, firstNameColumn: 'C' })).toContain(
      'Nachnamen in Spalte B, Vornamen in C ab Zeile 4',
    );
  });

  it('shows nothing while there is no saved layout', async () => {
    await load([]);
    expect(el().querySelector('details')).toBeNull();
  });

  it('lists the layouts and marks one that is no longer used', async () => {
    await load([saved({}), saved({ id: 'l2', name: 'Alt', valid: false })]);
    expect(el().querySelector('summary')?.textContent).toContain('Gespeicherte Aufbauten (2)');
    const rows = [...el().querySelectorAll('li')];
    expect(rows[0].textContent).toContain('Namen in Spalte B ab Zeile 4');
    expect(rows[1].textContent).toContain('unvollständig');
  });

  it('renames a layout and shows the backend’s message', async () => {
    await load([saved({})]);
    button('Umbenennen').click();
    fixture.detectChanges();
    const input = el().querySelector('input') as HTMLInputElement;
    input.value = 'Handplan Wohnbereich';
    input.dispatchEvent(new Event('input'));
    button('Speichern').click();
    const req = httpMock.expectOne(`${url}/l1`);
    expect(req.request.method).toBe('PUT');
    expect(req.request.body).toEqual({ name: 'Handplan Wohnbereich' });
    req.flush(saved({ name: 'Handplan Wohnbereich' }));
    await fixture.whenStable();
    fixture.detectChanges();
    expect(el().querySelector('li strong')?.textContent).toBe('Handplan Wohnbereich');

    button('Umbenennen').click();
    fixture.detectChanges();
    button('Speichern').click();
    httpMock
      .expectOne(`${url}/l1`)
      .flush(
        { detail: 'x', errors: [{ field: 'name', message: 'Name: höchstens 200 Zeichen' }] },
        { status: 400, statusText: 'Bad Request' },
      );
    await fixture.whenStable();
    fixture.detectChanges();
    expect(el().querySelector('.error')?.textContent).toContain('höchstens 200 Zeichen');
  });

  it('asks once more in the row before deleting', async () => {
    await load([saved({}), saved({ id: 'l2', name: 'Zweiter' })]);
    button('Löschen').click();
    fixture.detectChanges();
    httpMock.expectNone(`${url}/l1`);
    expect(el().textContent).toContain('Wirklich löschen?');
    button('Löschen').click();
    const req = httpMock.expectOne(`${url}/l1`);
    expect(req.request.method).toBe('DELETE');
    req.flush(null, { status: 204, statusText: 'No Content' });
    await fixture.whenStable();
    fixture.detectChanges();
    expect([...el().querySelectorAll('li strong')].map((s) => s.textContent)).toEqual(['Zweiter']);
  });
});
