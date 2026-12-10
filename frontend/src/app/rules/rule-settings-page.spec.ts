import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Component, input, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { CurrentUser } from '../auth/current-user';
import { todayIso } from '../shiftcodes/shift-code';
import { TEST_SETTINGS, provideTestSettings } from '../testing/test-settings';
import { azubiSwitch, groupRule, ruleSetting, weekendsRule } from '../testing/test-rule-settings';
import { RuleSettingsPage } from './rule-settings-page';
import { TemplateRulesSection } from './template-rules-section';

/** Stands in for "Eigene Regeln" (tested on its own), so this test only sees the catalogue's requests. */
@Component({ selector: 'app-template-rules-section', template: '' })
class FakeTemplateRulesSection {
  readonly date = input('');
}

describe('RuleSettingsPage', () => {
  let fixture: ComponentFixture<RuleSettingsPage>;
  let httpMock: HttpTestingController;
  const url = `${TEST_SETTINGS.apiUrl}/rule-settings`;
  const el = () => fixture.nativeElement as HTMLElement;
  const rows = () => [...el().querySelectorAll('.row')] as HTMLElement[];
  const isPdl = signal(true);

  beforeEach(async () => {
    isPdl.set(true);
    await TestBed.configureTestingModule({
      imports: [RuleSettingsPage],
      providers: [
        provideRouter([]),
        provideHttpClient(),
        provideHttpClientTesting(),
        provideTestSettings(),
        { provide: CurrentUser, useValue: { isPdl } },
      ],
    })
      .overrideComponent(RuleSettingsPage, {
        remove: { imports: [TemplateRulesSection] },
        add: { imports: [FakeTemplateRulesSection] },
      })
      .compileComponents();
    httpMock = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(RuleSettingsPage);
    fixture.detectChanges();
  });

  afterEach(() => httpMock.verify());

  async function answer(settings: object[]) {
    const req = httpMock.expectOne((r) => r.url === url);
    expect(req.request.params.get('date')).toBe(todayIso());
    req.flush(settings);
    await fixture.whenStable();
  }

  it('lists the rules with strength, hours and whether they were changed, switches apart', async () => {
    await answer([
      ruleSetting({}),
      ruleSetting({ type: 'MAX_HOURS_PER_DAY', label: 'Höchstens Stunden pro Tag', strength: 'SOFT', weight: 3, hours: 9, lawHours: 10, validFrom: '2026-12-01', isDefault: false }),
      groupRule({ active: false }),
      azubiSwitch(),
    ]);
    const [rest, max, group, azubi] = rows();
    expect(rest.textContent).toContain('Hart');
    expect(rest.textContent).toContain('11 h');
    expect(rest.textContent).toContain('Standard');
    expect(max.textContent).toContain('Weich · Gewicht 3');
    expect(max.querySelector('.tag.differs')?.textContent).toContain('9 h · Gesetz 10 h');
    expect(max.textContent).toContain('geändert ab 01.12.2026');
    expect(group.classList).toContain('off');
    expect(group.textContent).toContain('aus');
    expect(azubi.closest('ul')).not.toBe(rest.closest('ul'));
    expect(azubi.textContent).toContain('an');
  });

  it('says when a rule with hours has no number yet', async () => {
    await answer([ruleSetting({ type: 'HOURS_NEAR_SOLL', label: 'Monatsstunden nahe am Soll', strength: 'SOFT', hours: null, lawHours: null, hasHours: true })]);
    expect(rows()[0].querySelector('.tag.num')?.textContent).toContain('Stunden nicht festgelegt');
  });

  it('points the staffing rules to "Besetzung"', async () => {
    await answer([ruleSetting({ type: 'MIN_STAFF', label: 'Mindestbesetzung pro Dienst', hours: null, lawHours: null })]);
    expect(rows()[0].querySelector('.sub')?.textContent).toContain('unter „Besetzung“');
  });

  it('opens the edit panel for the PDL', async () => {
    await answer([ruleSetting({})]);
    (el().querySelector('.row .edit') as HTMLButtonElement).click();
    await fixture.whenStable();
    expect(el().querySelector('app-rule-setting-form h2')?.textContent).toContain('Ruhezeit');
  });

  it('shows no edit buttons to a WBL', async () => {
    isPdl.set(false);
    await answer([ruleSetting({})]);
    expect(el().querySelector('.row .edit')).toBeNull();
  });

  it('loads the rules for another day', async () => {
    await answer([ruleSetting({})]);
    const input = el().querySelector('input[type=date]') as HTMLInputElement;
    input.value = '2027-01-01';
    input.dispatchEvent(new Event('change'));
    fixture.detectChanges();
    const req = httpMock.expectOne((r) => r.url === url);
    expect(req.request.params.get('date')).toBe('2027-01-01');
    req.flush([]);
  });

  it('explains a missing permission (403)', async () => {
    httpMock.expectOne((r) => r.url === url).flush('no', { status: 403, statusText: 'Forbidden' });
    await fixture.whenStable();
    expect(el().querySelector('.state-title')?.textContent).toContain('Keine Berechtigung');
  });

  it('shows learning and suggestion weights in their own sections', async () => {
    await answer([
      ruleSetting({}),
      ruleSetting({ type: 'PREFERENCE_LEARNING', label: 'Kann nur / lieber aus den Plänen lernen', kind: 'LEARNING', strength: null, hours: null, lawHours: null, onlyPercent: 80, likesPercent: 70, minShifts: null }),
      ruleSetting({ type: 'TEST_WEIGHT', label: 'Testgewicht A', kind: 'WEIGHT', strength: 'SOFT', weight: 5, hours: null, lawHours: null }),
    ]);
    const heads = [...el().querySelectorAll('h2')].map((h) => h.textContent?.replace(/\s+/g, ' ').trim());
    expect(heads).toContain('Aus den Plänen lernen 1');
    expect(heads).toContain('Gewichte für Vorschläge 1');
    const weightRow = rows().find((r) => r.textContent?.includes('Testgewicht A'))!;
    expect(weightRow.textContent).toContain('Gewicht 5');
    expect(rows().find((r) => r.textContent?.includes('lernen'))!.textContent).toContain('Kann nur ab 80 %');
  });

  it('shows the weekend numbers on the weekend rule', async () => {
    await answer([weekendsRule({ minFreeWeekends: 2, minWorkedWeekends: 1 })]);
    expect(rows()[0].textContent).toContain('Wochenenden: frei und gearbeitet');
    expect(rows()[0].textContent).toContain('Hart');
    expect(rows()[0].textContent).toContain('mind. 2 frei · mind. 1 gearbeitet');
  });
});
