import { violation } from '../testing/test-violations';
import {
  Violation,
  compactDays,
  countKinds,
  groupViolations,
  isAsk,
  ruleTitle,
} from './violations';

const names = {
  people: new Map([
    ['e1', 'Muster, Anna'],
    ['e2', 'Beispiel, Ben'],
  ]),
  stations: new Map([['b1', 'Altbau (AB)']]),
};

describe('violation groups', () => {
  it('writes days short, joining following days', () => {
    expect(compactDays(['2026-12-01', '2026-12-02', '2026-12-03', '2026-12-08'])).toBe(
      '1.–3., 8. Dez.',
    );
    expect(compactDays(['2026-12-05', '2026-12-05'])).toBe('5. Dez.');
    expect(compactDays(['2026-12-31', '2027-01-01'])).toBe('31.12.2026, 01.01.2027');
    expect(compactDays([])).toBe('');
  });

  it('groups by rule and person: hard first, then questions to confirm, then soft; the most first; loses nothing', () => {
    const list: Violation[] = [
      ...['01', '02', '03'].map((d) => violation({ date: `2026-12-${d}`, employeeId: 'e2' })),
      violation({ date: '2026-12-04', employeeId: 'e1' }),
      violation({
        rule: 'IDEAL_STAFF',
        strength: 'SOFT',
        employeeId: null,
        buildingId: 'b1',
        message: 'Früh: 1 Helfer weniger als besser',
      }),
      violation({
        rule: 'IDEAL_STAFF',
        strength: 'SOFT',
        employeeId: null,
        buildingId: 'b1',
        date: '2026-12-02',
        message: 'Früh: 1 Helfer weniger als besser',
      }),
      violation({ rule: 'REST_TIME', employeeId: 'e1', hint: 'Spät vor Früh?' }),
    ];
    const groups = groupViolations(list, names);
    expect(groups.map((g) => [g.rule, g.kind, g.count])).toEqual([
      ['REST_TIME', 'HARD', 1],
      ['GROUP_MISSING', 'ASK', 4],
      ['IDEAL_STAFF', 'SOFT', 2],
    ]);
    expect(groups.reduce((n, g) => n + g.count, 0)).toBe(list.length);

    const missing = groups[1];
    expect(missing.title).toBe('Gruppe fehlt');
    expect(missing.fix).toBe('Gruppe festlegen');
    expect(missing.subjects.map((s) => [s.name, s.count, s.days])).toEqual([
      ['Beispiel, Ben', 3, '1.–3. Dez.'],
      ['Muster, Anna', 1, '4. Dez.'],
    ]);
    expect(missing.subjects[0].messages).toEqual(['Gruppe fehlt – bitte festlegen']);

    expect(groups[0].subjects[0].hints).toEqual(['Spät vor Früh?']); // REST_TIME
    const staffing = groups[2];
    expect([staffing.hard, staffing.soft, staffing.fix]).toEqual([0, 2, null]);
    expect(staffing.subjects).toMatchObject([
      { id: 'b1', name: 'Altbau (AB)', isPerson: false, count: 2 },
    ]);
  });

  it('keeps rules and people it does not know by name', () => {
    const [g] = groupViolations([violation({ rule: 'SOMETHING_NEW', employeeId: 'x9' })], names);
    expect(g.title).toBe('SOMETHING_NEW');
    expect(g.subjects[0].name).toBe('Unbekannte Person');
    expect(ruleTitle('MAX_NIGHTS_IN_ROW')).toBe('Zu viele Nächte am Stück');
    expect(ruleTitle('WEEKENDS')).toBe('Wochenenden (frei / gearbeitet)');
  });

  it('names a shift outside "Aktiv ab / bis" and links to the person', () => {
    const [g] = groupViolations(
      [
        violation({
          rule: 'ACTIVE_DATES',
          employeeId: 'e1',
          date: '2026-12-20',
          message: 'Testtext',
        }),
      ],
      names,
    );
    expect([g.title, g.hard, g.fix]).toEqual([
      'Dienst außerhalb von „Aktiv ab / bis“',
      1,
      '„Aktiv ab / bis“ prüfen',
    ]);
    expect(g.subjects[0].name).toBe('Muster, Anna');
  });

  describe('questions to confirm (as the backend counts score.ask)', () => {
    const unconfirmed = violation({
      rule: 'CAN_ONLY',
      hint: 'Bitte bestätigen: Kann Anna auch Spät?',
    });
    const confirmed = violation({
      rule: 'CAN_ONLY',
      hint: null,
      message: 'Muster, Anna: Spät am 3.12., kann nur Früh',
    });

    it('are "Gruppe fehlt" and an unconfirmed "kann nur" of a person, only when HARD', () => {
      expect(isAsk(violation({}))).toBe(true);
      expect(isAsk(unconfirmed)).toBe(true);
      expect(isAsk(confirmed)).toBe(false);
      expect(isAsk(violation({ rule: 'REST_TIME' }))).toBe(false);
      expect(isAsk(violation({ strength: 'SOFT' }))).toBe(false);
      expect(isAsk(violation({ employeeId: null }))).toBe(false);
      expect(
        countKinds([
          violation({}),
          unconfirmed,
          confirmed,
          violation({ rule: 'IDEAL_STAFF', strength: 'SOFT' }),
        ]),
      ).toEqual({
        hard: 1,
        ask: 2,
        soft: 1,
      });
    });

    it('keeps an unconfirmed "kann nur" in its own group, apart from the confirmed ones', () => {
      const groups = groupViolations([confirmed, unconfirmed], names);
      expect(groups.map((g) => [g.rule, g.kind, g.title, g.fix])).toEqual([
        ['CAN_ONLY', 'HARD', 'Kann nur', '„Kann nur“ prüfen'],
        ['CAN_ONLY:ASK', 'ASK', '„Kann nur“ bestätigen', '„Kann nur“ prüfen'],
      ]);
    });
  });
});
