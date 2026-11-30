import { Schedule, ScheduleEntry, SchedulePerson } from '../schedule/schedule';

/** An invented entry (F6 Früh in AB); override any field. */
export function entry(o: Partial<ScheduleEntry>): ScheduleEntry {
  return {
    assignmentId: `a-${o.date ?? '2026-12-01'}-${o.code ?? 'F6'}`,
    date: '2026-12-01',
    shiftCodeId: 'c-f6',
    code: 'F6',
    label: 'Frühdienst',
    category: 'FRUEH',
    start: '06:15',
    end: '13:45',
    start2: null,
    end2: null,
    hours: '7.00',
    stationCode: 'AB',
    locked: false,
    ...o,
  };
}

/** An invented person of a saved month (never a real name). */
export function schedulePerson(o: Partial<SchedulePerson>): SchedulePerson {
  return {
    employeeId: 'e1',
    name: 'Muster, Anna',
    group: 'FACHKRAFT',
    homeStationCode: 'AB',
    active: true,
    activeFrom: '2020-01-01',
    activeUntil: null,
    balance: { soll: 154, saldoVm: -2.5, ist: 150, saldo: -6.5 },
    entries: [entry({})],
    ...o,
  };
}

export function schedule(o: Partial<Schedule> = {}): Schedule {
  return {
    scheduleId: 's1',
    month: '2026-12',
    status: 'CHOSEN',
    days: Array.from({ length: 31 }, (_, i) => `2026-12-${String(i + 1).padStart(2, '0')}`),
    people: [
      schedulePerson({
        entries: [
          entry({}),
          entry({
            date: '2026-12-02',
            code: 'UR',
            label: 'Urlaub',
            category: 'ABWESEND',
            start: null,
            end: null,
            stationCode: null,
            locked: true,
          }),
        ],
      }),
      schedulePerson({
        employeeId: 'e2',
        name: 'Beispiel, Ben',
        group: null,
        homeStationCode: 'NB',
        balance: null,
        entries: [
          entry({
            code: 'N',
            label: 'Nachtdienst',
            category: 'NACHT',
            stationCode: 'NB',
            start: '21:00',
            end: '06:30',
          }),
        ],
      }),
    ],
    ...o,
  };
}
