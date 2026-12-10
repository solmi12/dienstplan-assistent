import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { TEST_SETTINGS, provideTestSettings } from '../testing/test-settings';
import { azubiSwitch, ruleSetting, weekendsRule } from '../testing/test-rule-settings';
import { RuleSetting } from './rule-setting';
import { RuleSettingForm } from './rule-setting-form';

describe('RuleSettingForm', () => {
  let fixture: ComponentFixture<RuleSettingForm>;
  let httpMock: HttpTestingController;
  const url = `${TEST_SETTINGS.apiUrl}/rule-settings`;
  const el = () => fixture.nativeElement as HTMLElement;
  const saved: string[] = [];

  async function open(setting: RuleSetting) {
    await TestBed.configureTestingModule({
      imports: [RuleSettingForm],
      providers: [provideHttpClient(), provideHttpClientTesting(), provideTestSettings()],
    }).compileComponents();
    httpMock = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(RuleSettingForm);
    fixture.componentRef.setInput('setting', setting);
    fixture.componentRef.setInput('from', '2026-12-01');
    fixture.componentInstance.saved.subscribe((m) => saved.push(m));
    fixture.detectChanges();
    await fixture.whenStable();
  }

  const control = <T extends HTMLElement>(name: string, value?: string) =>
    el().querySelector<T>(`[formcontrolname="${name}"]${value ? `[value="${value}"]` : ''}`);

  function type(name: string, value: string) {
    const input = control<HTMLInputElement | HTMLSelectElement>(name)!;
    input.value = value;
    input.dispatchEvent(new Event('input'));
    input.dispatchEvent(new Event('change'));
  }

  function click(text: string) {
    [...el().querySelectorAll<HTMLButtonElement>('button')].find((b) => b.textContent?.trim() === text)!.click();
  }

  const settle = () => new Promise((r) => setTimeout(r));

  beforeEach(() => (saved.length = 0));
  afterEach(() => httpMock.verify());

  it('changes a rule to soft with a weight and other hours, from a date', async () => {
    await open(ruleSetting({}));
    expect(el().textContent).toContain('Gesetz (ArbZG): 11 h');
    control<HTMLInputElement>('strength', 'SOFT')!.click();
    await fixture.whenStable();
    type('weight', '4');
    type('hours', '12');
    fixture.detectChanges();
    expect(el().textContent).toContain('Weicht vom Gesetz ab (ArbZG: 11 h)');
    click('Speichern');
    await settle();

    const req = httpMock.expectOne({ method: 'PUT', url: `${url}/REST_TIME` });
    expect(req.request.body).toEqual({ active: true, strength: 'SOFT', weight: 4, hours: 12, validFrom: '2026-12-01' });
    req.flush(ruleSetting({}));
    await settle();
    expect(saved).toEqual(['„Ruhezeit zwischen zwei Diensten“ gespeichert']);
  });

  it('asks for a weight before saving a soft rule', async () => {
    await open(ruleSetting({}));
    control<HTMLInputElement>('strength', 'SOFT')!.click();
    await fixture.whenStable();
    click('Speichern');
    await settle();
    fixture.detectChanges();
    expect(el().querySelector('.error')?.textContent).toContain('braucht ein Gewicht');
    httpMock.expectNone(`${url}/REST_TIME`);
  });

  it('asks the allowed deviation of a rule with hours but no number yet (HOURS_NEAR_SOLL)', async () => {
    await open(
      ruleSetting({
        type: 'HOURS_NEAR_SOLL',
        label: 'Monatsstunden nahe am Soll',
        strength: 'SOFT',
        hours: null,
        lawHours: null,
        hasHours: true,
      }),
    );
    expect(control('hours')).toBeTruthy();
    expect(el().textContent).toContain('Noch nicht festgelegt');
    click('Speichern');
    await settle();
    fixture.detectChanges();
    expect(el().textContent).toContain('Stunden fehlen');
    httpMock.expectNone(`${url}/HOURS_NEAR_SOLL`);
    type('weight', '2');
    type('hours', '8');
    click('Speichern');
    await settle();
    const req = httpMock.expectOne({ method: 'PUT', url: `${url}/HOURS_NEAR_SOLL` });
    expect(req.request.body).toEqual({ active: true, strength: 'SOFT', weight: 2, hours: 8, validFrom: '2026-12-01' });
    req.flush(ruleSetting({ type: 'HOURS_NEAR_SOLL', hours: 8 }));
    await settle();
  });

  it('offers no "Hart" for a rule that is always soft (LIKES)', async () => {
    await open(
      ruleSetting({ type: 'LIKES', label: 'Lieber', strength: 'SOFT', hours: null, lawHours: null, hasHours: false, softOnly: true }),
    );
    expect(control('strength', 'HARD')).toBeNull();
    expect(el().textContent).toContain('Immer weich');
    expect(control('weight')).toBeTruthy();
    expect(control('hours')).toBeNull();
  });

  it('shows only on/off for a switch', async () => {
    await open(azubiSwitch());
    expect(control('strength')).toBeNull();
    expect(control('hours')).toBeNull();
    control<HTMLInputElement>('active')!.click();
    click('Speichern');
    await settle();
    const req = httpMock.expectOne({ method: 'PUT', url: `${url}/AZUBI_COUNTS_AS_HELFER` });
    expect(req.request.body).toMatchObject({ active: false, strength: null, hours: null });
    req.flush(azubiSwitch({ active: false }));
    await settle();
  });

  it('shows the backend message when it refuses (e.g. a later setting exists)', async () => {
    await open(ruleSetting({}));
    click('Speichern');
    await settle();
    httpMock
      .expectOne(`${url}/REST_TIME`)
      .flush({ detail: 'Es gibt schon eine Einstellung ab 2027-01-01. Gültig ab darf nicht davor liegen.' }, { status: 409, statusText: 'Conflict' });
    await settle();
    fixture.detectChanges();
    expect(el().querySelector('.server-error')?.textContent).toContain('Es gibt schon eine Einstellung ab 2027-01-01');
    expect(saved).toEqual([]);
  });

  it('sets free and worked weekends, with the hint what a free weekend is', async () => {
    await open(weekendsRule());
    expect(el().textContent).toContain('Mindestens freie Wochenenden pro Monat');
    expect(el().textContent).toContain('Mindestens gearbeitete Wochenenden pro Monat');
    expect(el().textContent).toContain(
      'Ein Wochenende ist frei, wenn Samstag und Sonntag kein Dienst ist (Urlaub zählt als frei).',
    );
    expect(control<HTMLInputElement>('minFreeWeekends')!.value).toBe('1');
    type('minFreeWeekends', '2');
    type('minWorkedWeekends', '0');
    click('Speichern');
    await settle();
    const req = httpMock.expectOne({ method: 'PUT', url: `${url}/WEEKENDS` });
    expect(req.request.body).toEqual({
      active: true,
      strength: 'HARD',
      weight: null,
      hours: null,
      minFreeWeekends: 2,
      minWorkedWeekends: 0,
      validFrom: '2026-12-01',
    });
    req.flush(weekendsRule({ minFreeWeekends: 2, minWorkedWeekends: 0 }));
    await settle();
    expect(saved).toEqual(['„Wochenenden: frei und gearbeitet“ gespeichert']);
  });

  it('shows weekend errors next to each input, its own and the backend\'s', async () => {
    await open(weekendsRule());
    type('minFreeWeekends', '');
    click('Speichern');
    await settle();
    fixture.detectChanges();
    const errorAt = (name: string) => control(name)!.closest('label')!.querySelector('.error')?.textContent;
    expect(errorAt('minFreeWeekends')).toBe('Zahl fehlt');
    httpMock.expectNone(`${url}/WEEKENDS`);

    type('minFreeWeekends', '3');
    type('minWorkedWeekends', '2');
    click('Speichern');
    await settle();
    fixture.detectChanges();
    const sum = 'Frei + gearbeitet zusammen höchstens 4 (jeder Monat hat mindestens 4 Wochenenden)';
    expect(errorAt('minFreeWeekends')).toBe(sum);
    expect(errorAt('minWorkedWeekends')).toBe(sum);
    httpMock.expectNone(`${url}/WEEKENDS`);

    type('minFreeWeekends', '2');
    type('minWorkedWeekends', '2');
    click('Speichern');
    await settle();
    httpMock.expectOne(`${url}/WEEKENDS`).flush(
      {
        detail: 'Bitte die Eingaben prüfen',
        errors: [
          { field: 'minFreeWeekends', message: 'Backend-Text A' },
          { field: 'minWorkedWeekends', message: 'Backend-Text B' },
        ],
      },
      { status: 400, statusText: 'Bad Request' },
    );
    await settle();
    fixture.detectChanges();
    expect(errorAt('minFreeWeekends')).toBe('Backend-Text A');
    expect(errorAt('minWorkedWeekends')).toBe('Backend-Text B');
    expect(el().querySelector('.server-error')?.textContent).toContain('Bitte die markierten Felder prüfen.');
    expect(saved).toEqual([]);
  });

  it('shows no weekend inputs for other rules', async () => {
    await open(ruleSetting({}));
    expect(control('minFreeWeekends')).toBeNull();
  });

  const learning = (o: Partial<RuleSetting> = {}) =>
    ruleSetting({
      type: 'PREFERENCE_LEARNING',
      label: 'Kann nur / lieber aus den Plänen lernen',
      kind: 'LEARNING',
      strength: null,
      hours: null,
      lawHours: null,
      onlyPercent: 80,
      likesPercent: 70,
      minShifts: null,
      ...o,
    });
  const suggestionUrl = `${url}/PREFERENCE_LEARNING/suggestion`;

  it('offers the minimum shifts from the imports while none is saved; the PDL confirms and saves', async () => {
    await open(learning());
    httpMock.expectOne({ method: 'GET', url: suggestionUrl }).flush({ months: ['2026-12'], minShifts: 18 });
    await settle();
    fixture.detectChanges();
    expect(el().querySelector('.suggestion')?.textContent).toContain('Vorschlag aus Import: 18 Schichten – bitte bestätigen');
    expect(control<HTMLInputElement>('minShifts')!.value).toBe(''); // nothing taken by itself
    click('Übernehmen');
    fixture.detectChanges();
    expect(control<HTMLInputElement>('minShifts')!.value).toBe('18');
    expect(el().querySelector('.suggestion button')?.textContent?.trim()).toBe('Übernommen');
    click('Speichern');
    await settle();
    const req = httpMock.expectOne({ method: 'PUT', url: `${url}/PREFERENCE_LEARNING` });
    expect(req.request.body.minShifts).toBe(18);
    req.flush(learning({ minShifts: 18 }));
    await settle();
  });

  it('asks for no suggestion once a minimum is saved', async () => {
    await open(learning({ minShifts: 20 }));
    httpMock.expectNone(suggestionUrl);
    expect(el().querySelector('.suggestion')).toBeNull();
  });

  it('shows nothing when the imports give no suggestion or it fails', async () => {
    await open(learning());
    httpMock.expectOne(suggestionUrl).flush({ months: [], minShifts: null });
    await settle();
    fixture.detectChanges();
    expect(el().querySelector('.suggestion')).toBeNull();
  });

  it('never asks for a suggestion for other rules', async () => {
    await open(ruleSetting({}));
    httpMock.expectNone(suggestionUrl);
  });
});
