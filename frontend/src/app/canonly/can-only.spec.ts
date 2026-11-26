import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { TEST_SETTINGS, provideTestSettings } from '../testing/test-settings';
import { CanOnly, canOnlyLabel, ordered, preferenceLabel } from './can-only';
import { CanOnlyEditor } from './can-only-editor';
import { CanOnlyReview } from './can-only-review';

const entry = (o: Partial<CanOnly> = {}): CanOnly => ({
  employeeId: 'e1',
  name: 'Muster, Anna',
  shifts: ['FRUEH'],
  confirmed: false,
  ...o,
});
const putUrl = (id: string) => `${TEST_SETTINGS.apiUrl}/employees/${id}/can-only`;

describe('can-only labels', () => {
  it('names the shifts in fixed order', () => {
    expect(canOnlyLabel(['FRUEH'])).toBe('kann nur Früh');
    expect(canOnlyLabel(['NACHT', 'FRUEH'])).toBe('kann nur Früh und Nacht');
    expect(canOnlyLabel(['GETEILT', 'SPAET', 'FRUEH'])).toBe('kann nur Früh, Spät und Geteilt');
    expect(ordered(['NACHT', 'FRUEH', 'NACHT'])).toEqual(['FRUEH', 'NACHT']);
    expect(preferenceLabel('LIKES', ['SPAET'])).toBe('lieber Spät');
    expect(preferenceLabel('LIKES', ['SPAET', 'FRUEH'])).toBe('lieber Früh und Spät');
  });
});

function setup() {
  TestBed.configureTestingModule({
    providers: [provideHttpClient(), provideHttpClientTesting(), provideTestSettings()],
  });
  return TestBed.inject(HttpTestingController);
}

/** Lets a promise chain finish, then renders. */
async function settle(fixture: ComponentFixture<unknown>) {
  await new Promise((resolve) => setTimeout(resolve));
  fixture.detectChanges();
}

describe('CanOnlyEditor', () => {
  let fixture: ComponentFixture<CanOnlyEditor>;
  let http: HttpTestingController;
  let messages: string[];
  const el = () => fixture.nativeElement as HTMLElement;
  const button = (text: string) =>
    [...el().querySelectorAll('button')].find((b) =>
      b.textContent?.includes(text),
    ) as HTMLButtonElement;

  function render(e: CanOnly | null, canEdit = true) {
    http = setup();
    fixture = TestBed.createComponent(CanOnlyEditor);
    fixture.componentRef.setInput('employeeId', 'e1');
    fixture.componentRef.setInput('name', 'Muster, Anna');
    fixture.componentRef.setInput('entry', e);
    fixture.componentRef.setInput('canEdit', canEdit);
    messages = [];
    fixture.componentInstance.changed.subscribe((m) => messages.push(m));
    fixture.detectChanges();
  }

  afterEach(() => http.verify());

  it('confirms a suggestion with one click (same shifts)', async () => {
    render(entry({ shifts: ['FRUEH', 'SPAET'] }));
    expect(el().textContent).toContain('kann nur Früh und Spät');
    expect(el().textContent).toContain('Vorschlag aus dem Import');
    button('Bestätigen').click();
    const req = http.expectOne(putUrl('e1'));
    expect(req.request.method).toBe('PUT');
    expect(req.request.body).toEqual({ shifts: ['FRUEH', 'SPAET'] });
    req.flush(entry({ shifts: ['FRUEH', 'SPAET'], confirmed: true }));
    await settle(fixture);
    expect(messages).toEqual(['Muster, Anna: kann nur Früh und Spät bestätigt']);
  });

  it('changes the shifts, and needs at least one', async () => {
    render(entry({ confirmed: true }));
    expect(button('Bestätigen')).toBeUndefined();
    button('Ändern').click();
    fixture.detectChanges();
    const boxes = [...el().querySelectorAll('input[type=checkbox]')] as HTMLInputElement[];
    boxes[0].click(); // Früh off
    fixture.detectChanges();
    button('Speichern').click();
    fixture.detectChanges();
    expect(el().querySelector('.error')?.textContent).toContain('Mindestens eine Schicht');
    http.expectNone(putUrl('e1'));
    boxes[2].click(); // Nacht on
    button('Speichern').click();
    const req = http.expectOne(putUrl('e1'));
    expect(req.request.body).toEqual({ shifts: ['NACHT'] });
    req.flush(entry({ shifts: ['NACHT'], confirmed: true }));
    await settle(fixture);
    expect(messages[0]).toContain('kann nur Nacht gespeichert');
  });

  it('removes only after a second click and shows the backend text on errors', async () => {
    render(entry({ confirmed: true }));
    button('Entfernen').click();
    fixture.detectChanges();
    http.expectNone(putUrl('e1'));
    button('Wirklich entfernen?').click();
    const req = http.expectOne(putUrl('e1'));
    expect(req.request.method).toBe('DELETE');
    req.flush({ detail: 'Mitarbeiter nicht gefunden' }, { status: 404, statusText: 'Not Found' });
    await settle(fixture);
    expect(el().querySelector('.error')?.textContent).toContain('Mitarbeiter nicht gefunden');
    expect(messages).toEqual([]);
  });

  it('works the same for "lieber", against /likes', async () => {
    render(entry({ shifts: ['SPAET'] }));
    fixture.componentRef.setInput('kind', 'LIKES');
    fixture.detectChanges();
    expect(el().textContent).toContain('lieber Spät');
    button('Bestätigen').click();
    const req = http.expectOne(`${TEST_SETTINGS.apiUrl}/employees/e1/likes`);
    expect(req.request.method).toBe('PUT');
    req.flush(entry({ shifts: ['SPAET'], confirmed: true }));
    await settle(fixture);
    expect(messages).toEqual(['Muster, Anna: lieber Spät bestätigt']);
  });

  it('lets a WBL only read, and offers "Festlegen" without a restriction', () => {
    render(entry(), false);
    expect(el().querySelectorAll('button').length).toBe(0);
    TestBed.resetTestingModule();
    render(null);
    expect(el().textContent).toContain('Keine Einschränkung (kann alles)');
    expect(button('Festlegen')).toBeDefined();
  });
});

describe('CanOnlyReview', () => {
  let fixture: ComponentFixture<CanOnlyReview>;
  let http: HttpTestingController;
  let messages: string[];
  const el = () => fixture.nativeElement as HTMLElement;

  function render(entries: CanOnly[]) {
    http = setup();
    fixture = TestBed.createComponent(CanOnlyReview);
    fixture.componentRef.setInput('entries', entries);
    fixture.componentRef.setInput('canEdit', true);
    messages = [];
    fixture.componentInstance.changed.subscribe((m) => messages.push(m));
    fixture.detectChanges();
  }

  afterEach(() => http.verify());

  it('lists only unconfirmed suggestions, and nothing when all are confirmed', () => {
    render([entry({ confirmed: true })]);
    expect(el().querySelector('.review')).toBeNull();
    TestBed.resetTestingModule();
    render([entry(), entry({ employeeId: 'e2', name: 'Beispiel, Ben', confirmed: true })]);
    expect(el().querySelectorAll('li').length).toBe(1);
  });

  it('confirms all one after another, after a second click', async () => {
    render([entry(), entry({ employeeId: 'e2', name: 'Beispiel, Ben', shifts: ['NACHT'] })]);
    const all = el().querySelector('header .btn') as HTMLButtonElement;
    expect(all.textContent).toContain('Alle 2 bestätigen');
    all.click();
    fixture.detectChanges();
    expect(all.textContent).toContain('Wirklich alle 2');
    all.click();
    http.expectOne(putUrl('e1')).flush(entry({ confirmed: true }));
    await settle(fixture);
    const second = http.expectOne(putUrl('e2'));
    expect(second.request.body).toEqual({ shifts: ['NACHT'] });
    second.flush(entry({ employeeId: 'e2', confirmed: true }));
    await settle(fixture);
    expect(messages).toEqual(['2 Vorschläge bestätigt']);
  });

  it('stops at the first error and names the person', async () => {
    render([entry(), entry({ employeeId: 'e2', name: 'Beispiel, Ben' })]);
    const all = el().querySelector('header .btn') as HTMLButtonElement;
    all.click();
    fixture.detectChanges();
    all.click();
    http
      .expectOne(putUrl('e1'))
      .flush({ detail: 'Mitarbeiter nicht gefunden' }, { status: 404, statusText: 'Not Found' });
    await settle(fixture);
    http.expectNone(putUrl('e2'));
    expect(el().querySelector('.error')?.textContent).toContain(
      'Bei Muster, Anna hat es nicht geklappt',
    );
    expect(messages).toEqual([]);
  });
});
