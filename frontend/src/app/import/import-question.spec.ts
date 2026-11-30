import { ComponentFixture, TestBed } from '@angular/core/testing';
import { candidate, importedPerson, question } from '../testing/test-import';
import { AnswerDraft, emptyDraft } from './import-answers';
import { ImportQuestion } from './import-preview';
import { ImportQuestionCard } from './import-question';

describe('ImportQuestionCard', () => {
  let fixture: ComponentFixture<ImportQuestionCard>;
  const el = () => fixture.nativeElement as HTMLElement;
  let emitted: AnswerDraft[];

  function render(
    q: ImportQuestion,
    change: Partial<AnswerDraft> = {},
    errors: Record<string, string> = {},
  ) {
    fixture = TestBed.createComponent(ImportQuestionCard);
    fixture.componentRef.setInput('question', q);
    fixture.componentRef.setInput('draft', { ...emptyDraft(q), ...change });
    fixture.componentRef.setInput('errors', errors);
    fixture.componentRef.setInput('person', importedPerson({ row: 9 }));
    emitted = [];
    fixture.componentInstance.draftChange.subscribe((d) => emitted.push(d));
    fixture.detectChanges();
  }

  const similar = (c = candidate({})) =>
    question({ id: 'person:9', type: 'SIMILAR_PERSON', row: 9, text: 'Ähnlich?', candidates: [c] });

  it('emits the chosen action', () => {
    render(similar());
    const match = [...el().querySelectorAll('.option')].find((o) =>
      o.textContent?.includes('Ist diese Person'),
    )!;
    (match.querySelector('input') as HTMLInputElement).click();
    expect(emitted.at(-1)?.action).toBe('MATCH');
  });

  it('asks nothing more on MATCH when the employee is active and the contracts agree', () => {
    render(similar(), { action: 'MATCH' });
    expect(el().querySelector('.sub')).toBeNull();
    expect(el().querySelector('.fields')).toBeNull();
  });

  it('asks which contract counts, with both contracts; never "activate?" (retired)', () => {
    render(similar(candidate({ active: false, contractDiffers: true })), { action: 'MATCH' });
    const subs = [...el().querySelectorAll('.sub')].map((s) => s.textContent);
    expect(subs).toHaveLength(1);
    expect(el().textContent).not.toContain('aktivieren?');
    expect(subs[0]).toContain('Aus der Datei: 38,50 Std./Woche');
    expect(subs[0]).toContain('Bisherigen behalten: 40,00 Std./Woche');
  });

  it('shows a backend message for a field without an input under the answer', () => {
    render(similar(), { action: 'MATCH' }, { 'person:9.something': 'Testtext ohne Feld' });
    expect(el().textContent).toContain('Testtext ohne Feld');
  });

  it('shows the dates now and the proposed ones for days outside "Aktiv ab / bis"; nothing chosen', () => {
    const q = question({
      id: 'dates:9:e1',
      type: 'OUTSIDE_DATES',
      row: 9,
      text: 'Muster, Anna ist nur bis 29.12.2026 aktiv, die Datei hat aber Einträge am Mi 30.12., Do 31.12. …',
      cells: ['AF9', 'AG9'],
      activeDates: {
        employeeId: 'e1',
        employeeName: 'Muster, Anna',
        activeFrom: '2024-01-01',
        activeUntil: '2026-12-29',
        firstDay: '2026-12-30',
        lastDay: '2026-12-31',
        proposedFrom: '2024-01-01',
        proposedUntil: '2026-12-31',
      },
    });
    render(q);
    expect(el().textContent).toContain('In der App: aktiv ab 01.01.2024 bis 29.12.2026');
    const options = [...el().querySelectorAll('.option')];
    expect(options.map((o) => o.textContent?.trim())).toEqual([
      'Erweitern auf: aktiv ab 01.01.2024 bis 31.12.2026',
      'Diese Einträge auslassen',
    ]);
    expect(options.some((o) => (o.querySelector('input') as HTMLInputElement).checked)).toBe(false);
    expect(el().textContent).toContain('AF9');
    (options[0].querySelector('input') as HTMLInputElement).click();
    expect(emitted.at(-1)?.action).toBe('EXTEND_DATES');

    render({
      ...q,
      activeDates: {
        ...q.activeDates!,
        activeFrom: '2027-01-01',
        activeUntil: null,
        proposedFrom: '2026-12-30',
        proposedUntil: null,
      },
    });
    expect(el().querySelector('.option')?.textContent?.trim()).toBe(
      'Erweitern auf: aktiv ab 30.12.2026, unbefristet',
    );
  });

  it('suggests "Ganzer Tag" again when the category of a new code changes', () => {
    const q = question({ id: 'code:UR2', type: 'UNKNOWN_CODE', code: 'UR2', cells: ['C6'] });
    render(q, { action: 'DEFINE' });
    const category = [...el().querySelectorAll('select')][0] as HTMLSelectElement;
    category.value = 'ABWESEND';
    category.dispatchEvent(new Event('change'));
    expect(emitted.at(-1)?.code).toMatchObject({ category: 'ABWESEND', blocksDay: true });
  });

  it('names the codes of a conflict with an app entry; keeping the app entry is preselected', () => {
    const q = question({
      id: 'entry:9:2027-02-03:e1',
      type: 'ENTRY_CONFLICT',
      row: 9,
      text: 'Muster, Anna am Mi 03.02.: in der App UR (Urlaub), in der Datei F6. Was soll gelten?',
      code: 'F6',
      cells: ['E9'],
      conflict: {
        employeeId: 'e1',
        employeeName: 'Muster, Anna',
        date: '2027-02-03',
        appCode: 'UR',
        appLabel: 'Urlaub',
        fileCode: 'F6',
        recommended: 'KEEP_APP',
      },
    });
    render(q);
    const options = [...el().querySelectorAll('.option')];
    expect(options.map((o) => o.textContent?.trim())).toEqual([
      'UR (Urlaub) behalten – empfohlen',
      'F6 aus der Datei übernehmen',
    ]);
    expect((options[0].querySelector('input') as HTMLInputElement).checked).toBe(true);
    expect(el().textContent).toContain('E9');
    (options[1].querySelector('input') as HTMLInputElement).click();
    expect(emitted.at(-1)?.action).toBe('TAKE_FILE');
  });
});
