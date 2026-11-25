import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ShiftCode } from './shift-code';
import { TEST_SETTINGS, provideTestSettings } from '../testing/test-settings';
import { shiftCode } from '../testing/test-shift-codes';
import { ShiftCodeForm } from './shift-code-form';

describe('ShiftCodeForm', () => {
  let fixture: ComponentFixture<ShiftCodeForm>;
  let httpMock: HttpTestingController;
  const url = `${TEST_SETTINGS.apiUrl}/shift-codes`;
  const el = () => fixture.nativeElement as HTMLElement;
  const saved: string[] = [];

  async function open(code: ShiftCode | null) {
    await TestBed.configureTestingModule({
      imports: [ShiftCodeForm],
      providers: [provideHttpClient(), provideHttpClientTesting(), provideTestSettings()],
    }).compileComponents();
    httpMock = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(ShiftCodeForm);
    fixture.componentRef.setInput('code', code);
    fixture.componentInstance.saved.subscribe((m) => saved.push(m));
    fixture.detectChanges();
    await fixture.whenStable();
  }

  function type(name: string, value: string) {
    const input = el().querySelector<HTMLInputElement>(`[formcontrolname="${name}"]`)!;
    input.value = value;
    input.dispatchEvent(new Event('input'));
    input.dispatchEvent(new Event('change'));
  }

  function click(text: string) {
    const button = [...el().querySelectorAll<HTMLButtonElement>('button')].find(
      (b) => b.textContent?.trim() === text,
    )!;
    button.click();
  }

  /** Lets the HTTP call start (the click handler is async). */
  const settle = () => new Promise((r) => setTimeout(r));

  beforeEach(() => (saved.length = 0));
  afterEach(() => httpMock.verify());

  it('creates a new code and sends the values as written', async () => {
    await open(null);
    type('code', 'F9');
    type('label', 'Frühdienst neu');
    type('start', '06:00');
    type('end', '12:00');
    type('hours', '5,50');
    click('Speichern');
    await settle();

    const req = httpMock.expectOne({ method: 'POST', url });
    expect(req.request.body).toMatchObject({
      code: 'F9',
      start: '06:00',
      end: '12:00',
      hours: '5.50',
      allowedQualifications: null,
    });
    req.flush(shiftCode({ code: 'F9' }));
    await settle();
    expect(saved).toEqual(['F9 gespeichert']);
  });

  it('ticks "Ganzer Tag" for a new absence or school code until the PDL changes it by hand', async () => {
    await open(null);
    const blocks = () => el().querySelector<HTMLInputElement>('[formcontrolname="blocksDay"]')!;
    const category = el().querySelector<HTMLSelectElement>('[formcontrolname="category"]')!;
    const pick = async (value: string) => {
      category.value = value;
      category.dispatchEvent(new Event('change'));
      await fixture.whenStable();
    };
    expect(blocks().checked).toBe(false); // Frühdienst
    await pick('ABWESEND');
    expect(blocks().checked).toBe(true);
    await pick('SPAET');
    expect(blocks().checked).toBe(false);
    await pick('ABWESEND');
    blocks().click(); // PDL: this absence may go with a shift (like FW)
    await pick('SCHULE');
    expect(blocks().checked).toBe(false);
  });

  it('never changes "Ganzer Tag" of an existing code by itself', async () => {
    await open(shiftCode({ code: 'FW', category: 'ABWESEND', blocksDay: false }));
    const category = el().querySelector<HTMLSelectElement>('[formcontrolname="category"]')!;
    category.value = 'SCHULE';
    category.dispatchEvent(new Event('change'));
    await fixture.whenStable();
    expect(el().querySelector<HTMLInputElement>('[formcontrolname="blocksDay"]')!.checked).toBe(false);
  });

  it('shows field errors and sends nothing when inputs are missing', async () => {
    await open(null);
    click('Speichern');
    await settle();
    fixture.detectChanges();
    expect(el().textContent).toContain('Kürzel fehlt');
    expect(el().textContent).toContain('Bezeichnung fehlt');
    httpMock.expectNone(url);
  });

  it('shows the message from the backend when saving is refused', async () => {
    await open(shiftCode({ id: 'f6', code: 'F6' }));
    click('Speichern');
    await settle();
    httpMock
      .expectOne({ method: 'PUT', url: `${url}/f6` })
      .flush({ detail: 'Kürzel F6 gibt es schon' }, { status: 409, statusText: 'Conflict' });
    await settle();
    fixture.detectChanges();
    expect(el().querySelector('[role="alert"]')?.textContent).toContain('Kürzel F6 gibt es schon');
    expect(saved).toEqual([]);
  });

  it('asks once more before deleting', async () => {
    await open(shiftCode({ id: 'f6', code: 'F6', usedInPlans: false }));
    click('Löschen');
    await settle();
    fixture.detectChanges();
    httpMock.expectNone(`${url}/f6`); // first click only arms the button
    click('Wirklich löschen?');
    await settle();
    httpMock
      .expectOne({ method: 'DELETE', url: `${url}/f6` })
      .flush(null, { status: 204, statusText: 'No Content' });
    await settle();
    expect(saved).toEqual(['F6 gelöscht']);
  });

  it('offers no delete for a code used in plans, only retiring', async () => {
    await open(shiftCode({ id: 'f6', code: 'F6', usedInPlans: true }));
    const labels = [...el().querySelectorAll('button')].map((b) => b.textContent?.trim());
    expect(labels).not.toContain('Löschen');
    click('Ausmustern');
    await settle();
    httpMock
      .expectOne({ method: 'POST', url: `${url}/f6/retire` })
      .flush(shiftCode({ code: 'F6', active: false }));
    await settle();
    expect(saved).toEqual(['F6 ausgemustert']);
  });
});
