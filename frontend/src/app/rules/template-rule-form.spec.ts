import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { TEST_SETTINGS, provideTestSettings } from '../testing/test-settings';
import { employee } from '../testing/test-employees';
import { TEST_TEMPLATES, templateRule } from '../testing/test-template-rules';
import { TemplateRule } from './template-rule';
import { TemplateRuleForm } from './template-rule-form';

describe('TemplateRuleForm', () => {
  let fixture: ComponentFixture<TemplateRuleForm>;
  let httpMock: HttpTestingController;
  const url = `${TEST_SETTINGS.apiUrl}/template-rules`;
  const el = () => fixture.nativeElement as HTMLElement;
  const saved: string[] = [];

  async function open(rule: TemplateRule | null) {
    await TestBed.configureTestingModule({
      imports: [TemplateRuleForm],
      providers: [provideHttpClient(), provideHttpClientTesting(), provideTestSettings()],
    }).compileComponents();
    httpMock = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(TemplateRuleForm);
    fixture.componentRef.setInput('templates', TEST_TEMPLATES);
    fixture.componentRef.setInput('rule', rule);
    fixture.componentRef.setInput('employees', [employee({ id: 'e1', name: 'Muster, Anna' })]);
    fixture.componentRef.setInput('from', '2026-12-01');
    fixture.componentInstance.saved.subscribe((m) => saved.push(m));
    fixture.detectChanges();
    await fixture.whenStable();
  }

  const control = <T extends HTMLElement>(name: string, value?: string) =>
    el().querySelector<T>(`[formcontrolname="${name}"]${value ? `[value="${value}"]` : ''}`);
  async function choose(name: string, value: string) {
    const c = control<HTMLInputElement | HTMLSelectElement>(name)!;
    c.value = value;
    c.dispatchEvent(new Event('input'));
    c.dispatchEvent(new Event('change'));
    await fixture.whenStable();
  }
  const click = (text: string) =>
    [...el().querySelectorAll<HTMLButtonElement>('button')].find((b) => b.textContent?.trim() === text)!.click();
  const settle = () => new Promise((r) => setTimeout(r));

  beforeEach(() => (saved.length = 0));
  afterEach(() => httpMock.verify());

  it('shows only the template picker until a template is chosen', async () => {
    await open(null);
    expect(control('count')).toBeNull();
    expect(control('strength')).toBeNull();
  });

  it("adds a rule pre-filled with the template's suggestion, for one person", async () => {
    await open(null);
    await choose('template', 'MAX_DAYS_IN_ROW');
    expect(control<HTMLInputElement>('count')!.value).toBe('6');
    expect(control<HTMLInputElement>('strength', 'SOFT')!.checked).toBe(true);
    expect(el().textContent).toContain('Vorschlag aus dem Projektplan: 6');
    await choose('weight', '3');
    await choose('employee', 'e1');
    click('Speichern');
    await settle();
    const req = httpMock.expectOne({ method: 'POST', url });
    expect(req.request.body).toEqual({
      template: 'MAX_DAYS_IN_ROW',
      employeeId: 'e1',
      count: 6,
      weekdays: null,
      after: null,
      next: null,
      strength: 'SOFT',
      weight: 3,
      validFrom: '2026-12-01',
    });
    req.flush(templateRule({}));
    await settle();
    expect(saved).toEqual(['„Max. Tage am Stück“ gespeichert']);
  });

  it('shows weekday boxes for "Nie an Wochentagen" and sends the ticked days', async () => {
    await open(null);
    await choose('template', 'NEVER_ON_WEEKDAYS');
    expect(control('count')).toBeNull();
    const box = [...el().querySelectorAll('label.check')].find((l) => l.textContent?.trim() === 'Mi')!.querySelector('input')!;
    box.click();
    control<HTMLInputElement>('strength', 'HARD')!.click();
    await fixture.whenStable();
    click('Speichern');
    await settle();
    const req = httpMock.expectOne({ method: 'POST', url });
    expect(req.request.body).toMatchObject({ weekdays: ['WEDNESDAY'], strength: 'HARD', weight: null, count: null });
    req.flush(templateRule({}));
    await settle();
  });

  it('asks for hard or soft when the template has no suggestion, and sends nothing', async () => {
    await open(null);
    await choose('template', 'NOT_NEXT_DAY');
    click('Speichern');
    await settle();
    fixture.detectChanges();
    const errors = [...el().querySelectorAll('.error')].map((e) => e.textContent?.trim());
    expect(errors).toEqual(['Erster Dienst fehlt', 'Dienst am nächsten Tag fehlt', 'Hart oder weich wählen']);
    httpMock.expectNone(url);
  });

  it('changes an existing rule from a date (template fixed)', async () => {
    await open(templateRule({ id: 'r1', count: 6, strength: 'SOFT', weight: 3 }));
    expect(control('template')).toBeNull();
    await choose('count', '5');
    await choose('validFrom', '2027-01-01');
    click('Speichern');
    await settle();
    const req = httpMock.expectOne({ method: 'PUT', url: `${url}/r1` });
    expect(req.request.body).toMatchObject({ template: 'MAX_DAYS_IN_ROW', count: 5, validFrom: '2027-01-01' });
    req.flush(templateRule({}));
    await settle();
  });

  it('ends a rule on a last day', async () => {
    await open(templateRule({ id: 'r1' }));
    click('Beenden …');
    await fixture.whenStable();
    const day = el().querySelector<HTMLInputElement>('fieldset:last-of-type input[type=date]')!;
    day.value = '2026-12-31';
    day.dispatchEvent(new Event('change'));
    click('Regel beenden');
    await settle();
    const req = httpMock.expectOne({ method: 'POST', url: `${url}/r1/end` });
    expect(req.request.body).toEqual({ lastDay: '2026-12-31' });
    req.flush(templateRule({ validTo: '2026-12-31' }));
    await settle();
    expect(saved).toEqual(['„Max. Tage am Stück“ endet am 31.12.2026']);
  });

  it('does not end a rule before it started', async () => {
    await open(templateRule({ id: 'r1', validFrom: '2026-12-01' }));
    click('Beenden …');
    await fixture.whenStable();
    const day = el().querySelector<HTMLInputElement>('fieldset:last-of-type input[type=date]')!;
    day.value = '2026-11-01';
    day.dispatchEvent(new Event('change'));
    click('Regel beenden');
    await settle();
    fixture.detectChanges();
    expect(el().textContent).toContain('Nicht vor dem Beginn (01.12.2026)');
    httpMock.expectNone(`${url}/r1/end`);
  });

  it("shows the backend's field error next to the field", async () => {
    await open(templateRule({ id: 'r1' }));
    click('Speichern');
    await settle();
    httpMock
      .expectOne({ method: 'PUT', url: `${url}/r1` })
      .flush({ detail: 'Zahl: mindestens 1', errors: [{ field: 'count', message: 'Zahl: mindestens 1' }] }, { status: 400, statusText: 'Bad Request' });
    await settle();
    fixture.detectChanges();
    expect(el().querySelector('.error')?.textContent).toContain('Zahl: mindestens 1');
  });
});
