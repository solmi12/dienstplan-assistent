import { ComponentFixture, TestBed } from '@angular/core/testing';
import { candidate, replacementResult } from '../testing/test-replacement';
import { ReplacementResult } from './replacement';
import { ReplacementResultView } from './replacement-result';

describe('ReplacementResultView', () => {
  let fixture: ComponentFixture<ReplacementResultView>;
  const el = () => fixture.nativeElement as HTMLElement;
  const names = (selector: string) =>
    [...el().querySelectorAll(`${selector} .name`)].map((n) => n.textContent?.trim());

  async function show(result: ReplacementResult) {
    fixture = TestBed.createComponent(ReplacementResultView);
    fixture.componentRef.setInput('result', result);
    fixture.detectChanges();
    await fixture.whenStable();
  }

  const emergencyText = 'Kann nur Früh – nur im Notfall, PDL entscheidet';

  it('shows candidates in the backend order with their reasons, the top 3 first, then "mehr"', async () => {
    await show(
      replacementResult({
        candidates: [1, 2, 3, 4].map((rank) =>
          candidate({ employeeId: `e${rank}`, name: `Test, Person ${rank}`, rank }),
        ),
      }),
    );
    expect(names('.candidates')).toEqual(['Test, Person 1', 'Test, Person 2', 'Test, Person 3']);
    expect(el().querySelector('.candidates .reason')?.textContent).toContain('Testgrund passt');
    (el().querySelector('button.more') as HTMLButtonElement).click();
    fixture.detectChanges();
    expect(names('.candidates')).toHaveLength(4);
  });

  it('shows a "kann nur" candidate last, apart, as a warning, even with a better rank', async () => {
    await show(
      replacementResult({
        candidates: [
          candidate({
            employeeId: 'e9',
            name: 'Test, Notfall',
            rank: 1,
            lastResort: true,
            reasons: [{ kind: 'ASK', text: emergencyText }],
          }),
          candidate({ employeeId: 'e2', name: 'Test, Normal', rank: 2 }),
        ],
      }),
    );
    expect(names('.candidates')).toEqual(['Test, Normal']);
    const box = el().querySelector('.last-resort')!;
    expect(box.getAttribute('role')).toBe('note');
    expect(box.querySelector('h4')?.textContent).toContain('Nur im Notfall – PDL entscheidet');
    expect(names('.last-resort')).toEqual(['Test, Notfall']);
    expect(box.querySelector('.reason[data-kind="ASK"]')?.textContent).toContain(emergencyText);
    expect(box.querySelector('.rank')).toBeNull(); // no rank circle like a normal candidate
    // the warning comes after the normal list
    const list = el().querySelector('.candidates')!;
    expect(list.compareDocumentPosition(box) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
  });

  it('keeps the emergency box visible when nobody else is possible, and never hides it under "mehr"', async () => {
    await show(
      replacementResult({
        candidates: [candidate({ name: 'Test, Notfall', lastResort: true })],
      }),
    );
    expect(el().querySelector('.none')?.textContent).toContain('ohne eine harte Regel zu verletzen');
    expect(names('.last-resort')).toEqual(['Test, Notfall']);
    expect(el().querySelector('button.more')).toBeNull();
  });

  it('lists who is not possible, collapsed, with each reason', async () => {
    await show(
      replacementResult({
        candidates: [candidate({})],
        excluded: [
          { employeeId: 'e5', name: 'Test, Gesperrt', reasons: ['Testgrund A', 'Testgrund B'] },
          { employeeId: 'e6', name: 'Test, Auch', reasons: ['Testgrund C'] },
        ],
      }),
    );
    const details = el().querySelector('details.excluded') as HTMLDetailsElement;
    expect(details.open).toBe(false);
    expect(details.querySelector('summary')?.textContent?.trim()).toBe('Nicht möglich (2)');
    const first = details.querySelector(':scope > ul > li')!;
    expect(first.querySelector('strong')?.textContent).toBe('Test, Gesperrt');
    expect([...first.querySelectorAll('.why li')].map((l) => l.textContent)).toEqual([
      'Testgrund A',
      'Testgrund B',
    ]);
  });

  it('shows no emergency box and no "Nicht möglich" when there are none', async () => {
    await show(replacementResult({ candidates: [candidate({})] }));
    expect(el().querySelector('.last-resort')).toBeNull();
    expect(el().querySelector('details.excluded')).toBeNull();
  });

  it('shows the shift with both ranges of a split shift and its hours', async () => {
    await show(
      replacementResult({
        shift: {
          ...replacementResult().shift!,
          code: 'G1',
          label: 'Testdienst geteilt',
          start: '06:00',
          end: '10:00',
          start2: '17:00',
          end2: '20:00',
          hours: 7.5,
        },
        candidates: [candidate({})],
      }),
    );
    expect(el().querySelector('.shift')?.textContent?.replace(/\s+/g, ' ').trim()).toBe(
      'G1 Testdienst geteilt · 06:00–10:00 und 17:00–20:00 · 7,50 Std. · AB',
    );
  });

  it('shows the note instead of candidates for a day without a shift', async () => {
    await show(
      replacementResult({
        shift: null,
        note: 'Kein Dienst (UR)',
        excluded: [{ employeeId: 'e5', name: 'Test, Gesperrt', reasons: ['Testgrund A'] }],
      }),
    );
    expect(el().querySelector('.day-note')?.textContent?.trim()).toBe('Kein Dienst (UR)');
    expect(el().querySelector('.shift')).toBeNull();
    expect(el().querySelector('.candidates')).toBeNull();
    expect(el().querySelector('.none')).toBeNull();
    expect(el().querySelector('details.excluded')).toBeNull();
  });

  it('shows the new balance, or "Saldo unbekannt"', async () => {
    await show(
      replacementResult({
        candidates: [
          candidate({ employeeId: 'e1', name: 'Test, Eins', newSaldo: -4.5 }),
          candidate({ employeeId: 'e2', name: 'Test, Zwei', newSaldo: null }),
        ],
      }),
    );
    expect([...el().querySelectorAll('.saldo')].map((s) => s.textContent?.trim())).toEqual([
      'Saldo danach: -4,50 Std.',
      'Saldo unbekannt',
    ]);
  });
});
