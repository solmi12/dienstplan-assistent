import { schedule } from '../testing/test-schedule';
import { generated, openSlot, suggestion } from '../testing/test-suggestion';
import { scheduleRows } from '../schedule/schedule';
import {
  markSuggested,
  openSlotText,
  scoreText,
  variantsOf,
  wishesText,
  withSuggestion,
} from './suggestion';

describe('plan suggestion', () => {
  const sug = suggestion({
    generated: [
      generated({}),
      generated({ employeeId: 'e2', date: '2026-12-04', code: 'N', category: 'NACHT' }),
    ],
  });

  it('adds the suggested shifts to the people and keeps the plan entries', () => {
    const merged = withSuggestion(schedule(), sug);
    expect(merged.people[0].entries.map((e) => `${e.date} ${e.code}`)).toEqual([
      '2026-12-01 F6',
      '2026-12-02 UR',
      '2026-12-03 S1',
    ]);
    expect(merged.people[1].entries.map((e) => e.code)).toEqual(['N', 'N']);
    expect(schedule().people[0].entries).toHaveLength(2); // input unchanged
  });

  it('marks only the cells of suggested shifts', () => {
    const rows = markSuggested(scheduleRows(withSuggestion(schedule(), sug), false), sug);
    expect(rows[0].cells.get('2026-12-03')?.tone).toBe('suggested');
    expect(rows[0].cells.get('2026-12-01')?.tone).toBeUndefined(); // the PDL's / imported entry
    expect(rows[0].cells.get('2026-12-02')).toMatchObject({ code: 'UR', locked: true });
    expect(rows[1].cells.get('2026-12-04')?.tone).toBe('suggested');
  });

  it('writes open places and the score in German', () => {
    expect(openSlotText(openSlot())).toBe('Do 10.12. Früh, Fachkraft (AB)');
    expect(
      openSlotText(
        openSlot({ stationCode: null, buildingId: null, shift: 'NACHT', group: 'HELFER' }),
      ),
    ).toBe('Do 10.12. Nacht, Helfer');
    expect(scoreText({ hard: 0, ask: 0, soft: 0 })).toBe('keine harten Verstöße');
    expect(scoreText({ hard: 1, ask: 0, soft: 1 })).toBe('1 harter Verstoß · 1 weicher');
    expect(scoreText({ hard: 2, ask: 3, soft: 4 })).toBe(
      '2 harte Verstöße · 3 zu bestätigen · 4 weiche',
    );
    expect(scoreText({ hard: 0, ask: 1, soft: 0 })).toBe('keine harten Verstöße · 1 zu bestätigen');
  });

  it('splits an answer into its variants; an answer without variants is variant 1', () => {
    expect(variantsOf(sug).map((v) => v.variant)).toEqual([1]);
    const v2 = { ...sug, variant: 2, suggestionId: 'sug2', generated: [] };
    const all = variantsOf(suggestion({ variants: [{ ...sug, variant: 1 }, v2] }));
    expect(all.map((v) => [v.variant, v.suggestionId, v.month, v.generated.length])).toEqual([
      [1, 'sug1', '2026-12', 2],
      [2, 'sug2', '2026-12', 0],
    ]);
  });

  it('explains shifts against the wishes on hover and counts them', () => {
    const wishes = suggestion({
      generated: [
        generated({ againstLikes: true }),
        generated({ employeeId: 'e2', date: '2026-12-04', againstLikes: true, otherStation: true }),
      ],
    });
    const rows = markSuggested(scheduleRows(withSuggestion(schedule(), wishes), false), wishes);
    expect(rows[0].cells.get('2026-12-03')?.hint).toBe(
      'Vom Vorschlag · nicht bei „lieber“ der Person',
    );
    expect(rows[1].cells.get('2026-12-04')?.hint).toBe(
      'Vom Vorschlag · nicht bei „lieber“ der Person · nicht auf der eigenen Station',
    );
    expect(wishesText(wishes)).toBe(
      '2 Schichten gegen „lieber“ · 1 Schicht auf einer anderen Station',
    );
    expect(wishesText(sug)).toBe('');
  });
});
