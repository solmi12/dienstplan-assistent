import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { CurrentUser } from '../auth/current-user';
import { TEST_SETTINGS, provideTestSettings } from '../testing/test-settings';
import { employee } from '../testing/test-employees';
import { TEST_TEMPLATES, templateRule } from '../testing/test-template-rules';
import { TemplateRulesSection } from './template-rules-section';

describe('TemplateRulesSection', () => {
  let fixture: ComponentFixture<TemplateRulesSection>;
  let httpMock: HttpTestingController;
  const el = () => fixture.nativeElement as HTMLElement;
  const rows = () => [...el().querySelectorAll('.row')] as HTMLElement[];
  const isPdl = signal(true);

  beforeEach(async () => {
    isPdl.set(true);
    await TestBed.configureTestingModule({
      imports: [TemplateRulesSection],
      providers: [provideHttpClient(), provideHttpClientTesting(), provideTestSettings(), { provide: CurrentUser, useValue: { isPdl } }],
    }).compileComponents();
    httpMock = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(TemplateRulesSection);
    fixture.componentRef.setInput('date', '2026-12-01');
    fixture.detectChanges();
  });

  afterEach(() => httpMock.verify());

  async function answer(rules: object[]) {
    httpMock.expectOne(`${TEST_SETTINGS.apiUrl}/rule-templates`).flush(TEST_TEMPLATES);
    const req = httpMock.expectOne((r) => r.url === `${TEST_SETTINGS.apiUrl}/template-rules`);
    expect(req.request.params.get('date')).toBe('2026-12-01');
    req.flush(rules);
    httpMock.expectOne((r) => r.url === `${TEST_SETTINGS.apiUrl}/employees`).flush([employee({ id: 'e1', name: 'Muster, Anna' })]);
    await fixture.whenStable();
  }

  it('lists the rules in words, with who, hard/soft and dates', async () => {
    await answer([
      templateRule({}),
      templateRule({ id: 'r2', template: 'NEVER_ON_WEEKDAYS', label: 'Nie an Wochentagen', count: null, weekdays: ['WEDNESDAY'], employeeId: 'e1', strength: 'HARD', weight: null, validTo: '2026-12-31' }),
    ]);
    const [a, b] = rows();
    expect(a.querySelector('.name')?.textContent).toContain('Max. Tage am Stück: 6 Tage');
    expect(a.textContent).toContain('Alle');
    expect(a.textContent).toContain('Weich · Gewicht 3');
    expect(a.textContent).toContain('seit 01.12.2026');
    expect(b.querySelector('.name')?.textContent).toContain('Nie an Wochentagen: Mi');
    expect(b.textContent).toContain('Muster, Anna');
    expect(b.textContent).toContain('Hart');
    expect(b.textContent).toContain('bis 31.12.2026');
  });

  it('says so when no own rule applies that day', async () => {
    await answer([]);
    expect(el().querySelector('.empty')?.textContent).toContain('keine eigene Regel');
  });

  it('lets the PDL add a rule', async () => {
    await answer([]);
    const add = [...el().querySelectorAll('button')].find((b) => b.textContent?.includes('Regel hinzufügen'))!;
    add.click();
    await fixture.whenStable();
    expect(el().querySelector('app-template-rule-form h2')?.textContent).toContain('Regel hinzufügen');
  });

  it('is read-only for a WBL', async () => {
    isPdl.set(false);
    await answer([templateRule({})]);
    expect(el().textContent).not.toContain('Regel hinzufügen');
    expect(el().querySelector('.row .edit')).toBeNull();
  });
});
