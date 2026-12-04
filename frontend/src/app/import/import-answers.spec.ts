import { TEST_BUILDINGS } from '../testing/test-employees';
import { candidate, importedPerson, preview, question } from '../testing/test-import';
import {
  Drafts,
  conflictApplies,
  draftsFor,
  hoursForBackend,
  isHidden,
  marksHint,
  stationOptions,
  toAnswers,
  validateAnswers,
} from './import-answers';
import { ImportQuestion } from './import-preview';

describe('import answers', () => {
  const newPerson = question({ id: 'person:6', type: 'NEW_PERSON', row: 6, name: 'Muster, Anna' });
  const contractMissing = question({ id: 'contract:6', type: 'CONTRACT_MISSING', row: 6 });
  const similar = (c = candidate({})) =>
    question({ id: 'person:9', type: 'SIMILAR_PERSON', row: 9, candidates: [c] });
  const unknownCode = question({ id: 'code:F9', type: 'UNKNOWN_CODE', code: 'F9', cells: ['C6'] });
  const unknownMark = question({ id: 'mark:XB', type: 'UNKNOWN_MARK', code: 'XB', cells: ['C7'] });

  function setup(questions: ImportQuestion[], change: (d: Drafts) => void = () => {}) {
    const p = preview({ questions });
    const drafts = draftsFor(questions);
    change(drafts);
    const stations = stationOptions(TEST_BUILDINGS, questions, drafts);
    return { p, drafts, stations, errors: validateAnswers(p, drafts, stations) };
  }

  it('chooses nothing for the PDL, except the only candidate', () => {
    const drafts = draftsFor([newPerson, similar()]);
    expect(drafts['person:6'].action).toBeNull();
    expect(drafts['person:9'].action).toBeNull();
    expect(drafts['person:9'].employeeId).toBe('e1');
  });

  it('keeps answers to the same question after the preview is loaded again', () => {
    const old = draftsFor([newPerson]);
    old['person:6'].action = 'SKIP';
    const again = draftsFor([newPerson, unknownCode], old);
    expect(again['person:6'].action).toBe('SKIP');
    // unknown code: "Frei lassen" is chosen from the start (user decision 2026-11-30)
    expect(again['code:F9'].action).toBe('SKIP');
  });

  it('asks for an answer per question, but not for the month or a skipped person’s contract', () => {
    const month = question({ id: 'month', type: 'MONTH_MISSING' });
    expect(setup([month, newPerson, contractMissing]).errors).toEqual({
      'person:6': 'Bitte eine Antwort wählen',
      'contract:6': 'Bitte eine Antwort wählen',
    });
    const skipped = setup([newPerson, contractMissing], (d) => (d['person:6'].action = 'SKIP'));
    expect(isHidden(contractMissing, skipped.drafts)).toBe(true);
    expect(skipped.errors).toEqual({});
    // the backend still wants one answer per question
    expect(toAnswers(skipped.p, skipped.drafts)).toEqual([
      { questionId: 'person:6', action: 'SKIP' },
      { questionId: 'contract:6', action: 'LATER' },
    ]);
  });

  it('sends CREATE with group and station code, null = later', () => {
    const { p, drafts, errors } = setup([newPerson], (d) => {
      d['person:6'] = {
        ...d['person:6'],
        action: 'CREATE',
        group: 'HELFER',
        homeStationCode: 'AB',
      };
    });
    expect(errors).toEqual({});
    expect(toAnswers(p, drafts)).toEqual([
      { questionId: 'person:6', action: 'CREATE', group: 'HELFER', homeStationCode: 'AB' },
    ]);
  });

  it('offers stations created or re-activated in this import, and drops them when undone', () => {
    const inactive = question({ id: 'mark:ZZ', type: 'INACTIVE_STATION', code: 'NB' });
    const buildings = [TEST_BUILDINGS[0], { ...TEST_BUILDINGS[1], active: false }];
    const qs = [newPerson, unknownMark, inactive];
    const drafts = draftsFor(qs);
    expect(stationOptions(buildings, qs, drafts).map((s) => s.code)).toEqual(['AB']);
    drafts['mark:XB'] = {
      ...drafts['mark:XB'],
      action: 'CREATE_STATION',
      stationName: 'Wohnbereich 3',
    };
    drafts['mark:ZZ'] = { ...drafts['mark:ZZ'], action: 'ACTIVATE' };
    const options = stationOptions(buildings, qs, drafts);
    expect(options.map((s) => s.label)).toEqual([
      'Altbau (AB)',
      'Wohnbereich 3 (XB) – neu',
      'Neubau (NB) – wird aktiviert',
    ]);

    drafts['person:6'] = { ...drafts['person:6'], action: 'CREATE', homeStationCode: 'XB' };
    drafts['mark:XB'] = { ...drafts['mark:XB'], action: 'IGNORE' };
    const p = preview({ questions: qs });
    expect(
      validateAnswers(p, drafts, stationOptions(buildings, qs, drafts))['person:6.homeStationCode'],
    ).toContain('gibt es nicht mehr');
  });

  it('asks MATCH for the contract only when the backend says it is needed; never "activate?" (retired)', () => {
    const plain = setup([similar()], (d) => (d['person:9'].action = 'MATCH'));
    expect(plain.errors).toEqual({});
    expect(toAnswers(plain.p, plain.drafts)).toEqual([
      { questionId: 'person:9', action: 'MATCH', employeeId: 'e1' },
    ]);

    const q = similar(candidate({ active: false, contractDiffers: true }));
    const open = setup([q], (d) => (d['person:9'].action = 'MATCH'));
    expect(open.errors).toEqual({ 'person:9.contract': 'Bitte wählen, welcher Vertrag gilt' });
    const done = setup([q], (d) => {
      d['person:9'] = { ...d['person:9'], action: 'MATCH', contract: 'KEEP' };
    });
    expect(done.errors).toEqual({});
    expect(toAnswers(done.p, done.drafts)[0]).toEqual({
      questionId: 'person:9',
      action: 'MATCH',
      employeeId: 'e1',
      contract: 'KEEP',
    });
  });

  it('needs a chosen person when there are several candidates', () => {
    const q = question({
      id: 'person:9',
      type: 'SIMILAR_PERSON',
      candidates: [candidate({}), candidate({ employeeId: 'e2', name: 'Muster, Annika' })],
    });
    expect(setup([q], (d) => (d['person:9'].action = 'MATCH')).errors).toEqual({
      'person:9.employeeId': 'Bitte die Person wählen',
    });
  });

  it('checks contract hours and sends them with a point and 2 decimals', () => {
    const bad = setup([contractMissing], (d) => {
      d['contract:6'] = { ...d['contract:6'], action: 'SET', hours: '38,555' };
    });
    expect(bad.errors['contract:6.hours']).toBe('Wie im Vertrag, z. B. 38,50');
    const ok = setup([contractMissing], (d) => {
      d['contract:6'] = { ...d['contract:6'], action: 'SET', hours: '38,5', period: 'JAHR' };
    });
    expect(ok.errors).toEqual({});
    expect(toAnswers(ok.p, ok.drafts)[0]).toEqual({
      questionId: 'contract:6',
      action: 'SET',
      hours: '38.50',
      period: 'JAHR',
    });
    expect(hoursForBackend('104')).toBe('104.00');
    expect(hoursForBackend('7.5')).toBe('7.50');
  });

  it('checks a new code like the shift-code form and always sends "Ganzer Tag"', () => {
    const empty = setup([unknownCode], (d) => (d['code:F9'].action = 'DEFINE'));
    expect(empty.errors).toEqual({ 'code:F9.label': 'Bezeichnung fehlt' });

    const { p, drafts, errors } = setup([unknownCode], (d) => {
      d['code:F9'] = {
        ...d['code:F9'],
        action: 'DEFINE',
        code: {
          ...d['code:F9'].code!,
          label: 'Früh lang',
          start: '06:00',
          end: '14:30',
          breakMinutes: '30',
          hours: '8,00',
        },
      };
    });
    expect(errors).toEqual({});
    expect(toAnswers(p, drafts)[0]).toEqual({
      questionId: 'code:F9',
      action: 'DEFINE',
      label: 'Früh lang',
      category: 'FRUEH',
      start: '06:00',
      end: '14:30',
      start2: null,
      end2: null,
      breakMinutes: 30,
      hours: '8.00',
      countsForCare: true,
      blocksDay: false,
    });
  });

  it('needs a name for a new station', () => {
    const { errors } = setup([unknownMark], (d) => (d['mark:XB'].action = 'CREATE_STATION'));
    expect(errors).toEqual({ 'mark:XB.name': 'Name fehlt' });
  });

  it('asks to replace an existing month', () => {
    const q = question({ id: 'month-exists', type: 'MONTH_EXISTS' });
    expect(setup([q]).errors['month-exists']).toContain('Ersetzen');
    const ok = setup([q], (d) => (d['month-exists'].action = 'REPLACE'));
    expect(toAnswers(ok.p, ok.drafts)).toEqual([{ questionId: 'month-exists', action: 'REPLACE' }]);
  });

  it('names the stations of a person in the file, most used first', () => {
    const person = importedPerson({
      days: [
        { date: '2026-12-01', code: 'F6', marks: ['NB'], cell: 'C6' },
        { date: '2026-12-02', code: 'F6', marks: ['AB'], cell: 'D6' },
        { date: '2026-12-03', code: 'S', marks: ['AB'], cell: 'E6' },
      ],
    });
    expect(marksHint(person)).toBe('AB 2×, NB 1×');
    expect(marksHint(undefined)).toBe('');
  });

  // --- ENTRY_CONFLICT: file cell vs. an entry the PDL made in the app

  const conflict = (row: number, employeeId: string, date = '2027-02-03') =>
    question({
      id: `entry:${row}:${date}:${employeeId}`,
      type: 'ENTRY_CONFLICT',
      row,
      name: 'Muster, Anna',
      code: 'F6',
      cells: ['E6'],
      conflict: {
        employeeId,
        employeeName: 'Muster, Anna',
        date,
        appCode: 'UR',
        appLabel: 'Urlaub',
        fileCode: 'F6',
        recommended: 'KEEP_APP',
      },
    });

  it('keeps the app entry unless the PDL takes the file (KEEP_APP preselected)', () => {
    const known = conflict(6, 'e1');
    const plain = setup([known]);
    expect(plain.drafts[known.id].action).toBe('KEEP_APP');
    expect(plain.errors).toEqual({});
    expect(toAnswers(plain.p, plain.drafts)).toEqual([
      { questionId: known.id, action: 'KEEP_APP' },
    ]);
    const take = setup([known], (d) => (d[known.id].action = 'TAKE_FILE'));
    expect(toAnswers(take.p, take.drafts)).toEqual([{ questionId: known.id, action: 'TAKE_FILE' }]);
  });

  it("asks a similar person's conflicts only for the matched candidate, and sends no answer for the others", () => {
    const two = question({
      id: 'person:9',
      type: 'SIMILAR_PERSON',
      row: 9,
      candidates: [
        candidate({ employeeId: 'e1' }),
        candidate({ employeeId: 'e2', name: 'Muster, Anja' }),
      ],
    });
    const ofE1 = conflict(9, 'e1');
    const ofE2 = conflict(9, 'e2', '2027-02-04');
    const qs = [two, ofE1, ofE2];

    const open = setup(qs); // not decided yet: no conflict is shown
    expect([isHidden(ofE1, open.drafts), isHidden(ofE2, open.drafts)]).toEqual([true, true]);

    const matched = setup(qs, (d) =>
      Object.assign(d['person:9'], { action: 'MATCH', employeeId: 'e2' }),
    );
    expect(conflictApplies(ofE1, matched.drafts)).toBe(false);
    expect(conflictApplies(ofE2, matched.drafts)).toBe(true);
    expect(matched.errors).toEqual({});
    expect(toAnswers(matched.p, matched.drafts)).toEqual([
      { questionId: 'person:9', action: 'MATCH', employeeId: 'e2' },
      { questionId: ofE2.id, action: 'KEEP_APP' },
    ]);

    for (const action of ['CREATE', 'SKIP'] as const) {
      const other = setup(qs, (d) => (d['person:9'].action = action));
      expect(toAnswers(other.p, other.drafts).map((a) => a.questionId)).toEqual(['person:9']);
    }
  });

  // --- OUTSIDE_DATES: file days outside the employee's "Aktiv ab / bis"

  const outside = (row: number, employeeId: string) =>
    question({
      id: `dates:${row}:${employeeId}`,
      type: 'OUTSIDE_DATES',
      row,
      name: 'Muster, Anna',
      cells: ['AF6', 'AG6'],
      activeDates: {
        employeeId,
        employeeName: 'Muster, Anna',
        activeFrom: '2024-01-01',
        activeUntil: '2026-12-29',
        firstDay: '2026-12-30',
        lastDay: '2026-12-31',
        proposedFrom: '2024-01-01',
        proposedUntil: '2026-12-31',
      },
    });

  it('chooses nothing for days outside "Aktiv ab / bis": the PDL must pick', () => {
    const q = outside(6, 'e1');
    const open = setup([q]);
    expect(open.drafts[q.id].action).toBeNull();
    expect(open.errors).toEqual({ [q.id]: 'Bitte eine Antwort wählen' });
    const extend = setup([q], (d) => (d[q.id].action = 'EXTEND_DATES'));
    expect(toAnswers(extend.p, extend.drafts)).toEqual([
      { questionId: q.id, action: 'EXTEND_DATES' },
    ]);
    const skip = setup([q], (d) => (d[q.id].action = 'SKIP_SHIFTS'));
    expect(toAnswers(skip.p, skip.drafts)).toEqual([{ questionId: q.id, action: 'SKIP_SHIFTS' }]);
  });

  it("asks a similar person's dates only for the matched candidate; no answer for the others", () => {
    const two = question({
      id: 'person:9',
      type: 'SIMILAR_PERSON',
      row: 9,
      candidates: [
        candidate({ employeeId: 'e1' }),
        candidate({ employeeId: 'e2', name: 'Muster, Anja' }),
      ],
    });
    const ofE1 = outside(9, 'e1');
    const ofE2 = outside(9, 'e2');
    const matched = setup([two, ofE1, ofE2], (d) => {
      Object.assign(d['person:9'], { action: 'MATCH', employeeId: 'e1' });
      d[ofE1.id].action = 'SKIP_SHIFTS';
    });
    expect([isHidden(ofE1, matched.drafts), isHidden(ofE2, matched.drafts)]).toEqual([false, true]);
    expect(matched.errors).toEqual({});
    expect(toAnswers(matched.p, matched.drafts)).toEqual([
      { questionId: 'person:9', action: 'MATCH', employeeId: 'e1' },
      { questionId: ofE1.id, action: 'SKIP_SHIFTS' },
    ]);
    const created = setup([two, ofE1, ofE2], (d) => (d['person:9'].action = 'CREATE'));
    expect(created.errors).toEqual({});
    expect(toAnswers(created.p, created.drafts).map((a) => a.questionId)).toEqual(['person:9']);
  });
});
