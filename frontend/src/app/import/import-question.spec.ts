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

  it('asks to activate and which contract counts, with both contracts', () => {
    render(similar(candidate({ active: false, contractDiffers: true })), { action: 'MATCH' });
    const subs = [...el().querySelectorAll('.sub')].map((s) => s.textContent);
    expect(subs[0]).toContain('ist inaktiv');
    expect(subs[1]).toContain('Aus der Datei: 38,50 Std./Woche');
    expect(subs[1]).toContain('Bisherigen behalten: 40,00 Std./Woche');
  });

  it('shows a backend message for a field without an input under the answer', () => {
    render(similar(), { action: 'MATCH' }, { 'person:9.activate': 'Aktivieren fehlt' });
    expect(el().textContent).toContain('Aktivieren fehlt');
  });

  it('suggests "Ganzer Tag" again when the category of a new code changes', () => {
    const q = question({ id: 'code:UR2', type: 'UNKNOWN_CODE', code: 'UR2', cells: ['C6'] });
    render(q, { action: 'DEFINE' });
    const category = [...el().querySelectorAll('select')][0] as HTMLSelectElement;
    category.value = 'ABWESEND';
    category.dispatchEvent(new Event('change'));
    expect(emitted.at(-1)?.code).toMatchObject({ category: 'ABWESEND', blocksDay: true });
  });
});
