import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { ViolationList } from './violation-list';
import { violation } from '../testing/test-violations';

describe('ViolationList', () => {
  let fixture: ComponentFixture<ViolationList>;
  const el = () => fixture.nativeElement as HTMLElement;
  const people = new Map(
    Array.from({ length: 20 }, (_, i) => [`e${i}`, `Person ${String(i).padStart(2, '0')}`]),
  );

  function render(violations = [violation({})], canFix = true) {
    TestBed.configureTestingModule({ imports: [ViolationList], providers: [provideRouter([])] });
    fixture = TestBed.createComponent(ViolationList);
    const hard = violations.filter((v) => v.strength === 'HARD').length;
    fixture.componentRef.setInput('result', {
      hardCount: hard,
      softCount: violations.length - hard,
      violations,
    });
    fixture.componentRef.setInput('names', { people, stations: new Map() });
    fixture.componentRef.setInput('canFix', canFix);
    fixture.detectChanges();
  }

  it('shows 479 violations as one rule with one line per person', () => {
    const list = Array.from({ length: 479 }, (_, i) =>
      violation({
        employeeId: `e${i % 20}`,
        date: `2026-12-${String((i % 24) + 1).padStart(2, '0')}`,
      }),
    );
    render(list);
    const rule = el().querySelector('.rule') as HTMLDetailsElement;
    expect(el().querySelectorAll('.rule').length).toBe(1);
    expect(rule.querySelector('summary')?.textContent).toContain('Gruppe fehlt');
    expect(rule.querySelector('summary')?.textContent).toContain('479×');
    expect(rule.querySelector('summary')?.textContent).toContain('20 Personen');
    expect(rule.open).toBe(false); // big rule starts closed
    expect(el().querySelectorAll('.subject').length).toBe(20);
    // "Gruppe fehlt" is a question to confirm, not a hard error
    expect(el().querySelector('.counts')?.textContent).toContain('0 harte');
    expect(el().querySelector('.counts .badge.ask')?.textContent).toBe('479 zu bestätigen');
    expect(rule.classList).toContain('ask');
    expect(rule.classList).not.toContain('hard');
    expect(rule.querySelector('summary')?.textContent).toContain('zu bestätigen');
  });

  it('links "Gruppe festlegen" to the person in the staff list', () => {
    render([violation({ employeeId: 'e3' })]);
    const link = el().querySelector('a.fix') as HTMLAnchorElement;
    expect(link.textContent).toContain('Gruppe festlegen');
    expect(link.getAttribute('href')).toBe('/mitarbeitende?person=e3');
    expect((el().querySelector('.rule') as HTMLDetailsElement).open).toBe(true); // small rule starts open
  });

  it('shows no fix link to someone who cannot change people', () => {
    render([violation({})], false);
    expect(el().querySelector('a.fix')).toBeNull();
  });

  it('says so when there is nothing', () => {
    render([]);
    expect(el().textContent).toContain('Keine Regelverstöße');
  });
});
