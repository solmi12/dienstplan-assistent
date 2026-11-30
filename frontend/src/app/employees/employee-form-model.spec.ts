import { employee } from '../testing/test-employees';
import {
  EmployeeFormValue,
  contractHint,
  datesChanged,
  formValueFrom,
  mapServerErrors,
  otherStationOptions,
  toContractRequest,
  toRequest,
  validateContract,
  validateDates,
  validateForm,
} from './employee-form-model';

const TODAY = '2026-11-25';
const valid = (o: Partial<EmployeeFormValue> = {}): EmployeeFormValue => ({
  ...formValueFrom(null, TODAY),
  name: 'Muster, Anna',
  ...o,
});
const withContract = (o: Partial<EmployeeFormValue> = {}) =>
  valid({ withContract: true, contractName: 'Teilzeit', hours: '27,00', period: 'WOCHE', ...o });

describe('formValueFrom', () => {
  it('fills the form from a person exactly as stored', () => {
    const v = formValueFrom(employee({ name: 'Muster, Anna', title: 'Pflegefachkraft', group: 'HELFER', homeBuildingId: 'b2' }), TODAY);
    expect([v.name, v.title, v.group, v.building, v.withContract]).toEqual(['Muster, Anna', 'Pflegefachkraft', 'HELFER', 'b2', false]);
  });

  it('pre-selects nothing for a new person: no group, no building, no contract', () => {
    const v = formValueFrom(null, TODAY);
    expect([v.name, v.group, v.building, v.withContract, v.validFrom]).toEqual(['', '', '', false, TODAY]);
  });

  it('shows a missing group as not set, never guessed from the title', () => {
    const v = formValueFrom(employee({ title: 'Pflegefachkraft', group: null }), TODAY);
    expect(v.group).toBe('');
  });
});

describe('validateForm', () => {
  it('accepts a name alone (group, building and contract may come later)', () => {
    expect(validateForm(valid())).toEqual({});
  });

  it('checks name and title like the backend', () => {
    expect(validateForm(valid({ name: '  ' })).name).toBe('Name fehlt');
    expect(validateForm(valid({ name: 'x'.repeat(201) })).name).toBe('Höchstens 200 Zeichen');
    expect(validateForm(valid({ title: 'x'.repeat(201) })).title).toBe('Höchstens 200 Zeichen');
  });

  it('checks the contract only when it is entered now', () => {
    expect(validateForm(valid({ contractName: '', hours: 'abc' }))).toEqual({});
    expect(validateForm(withContract())).toEqual({});
    const e = validateForm(withContract({ contractName: '', hours: '', validFrom: '' }));
    expect(e).toEqual({ contractName: 'Vertragsname fehlt', hours: 'Stunden fehlen', validFrom: 'Gültig ab fehlt' });
  });

  it('accepts hours as written (point or comma) and rejects anything else', () => {
    for (const ok of ['40', '40.00', '27,00', '104,5', '1000']) {
      expect(validateForm(withContract({ hours: ok })).hours).toBeUndefined();
    }
    for (const bad of ['40,000', '27 h', '12345', '-5']) {
      expect(validateForm(withContract({ hours: bad })).hours).toBe('Wie im Vertrag, z. B. 40,00');
    }
    expect(validateForm(withContract({ hours: '0,00' })).hours).toBe('Stunden müssen größer als 0 sein');
  });
});

describe('toRequest', () => {
  it('sends empty choices as null = "not set yet"', () => {
    expect(toRequest(valid({ title: ' ' }), true)).toEqual({
      name: 'Muster, Anna',
      title: null,
      group: null,
      homeBuildingId: null,
      otherBuildingIds: [],
      contract: null,
      activeFrom: TODAY,
      activeUntil: null,
    });
  });

  it('sends the dates only when creating (later: PUT active-dates)', () => {
    expect(toRequest(valid({ activeUntil: '2027-03-31' }), false)).not.toHaveProperty('activeFrom');
    expect(toRequest(valid({ activeUntil: '2027-03-31' }), true)).toMatchObject({ activeFrom: TODAY, activeUntil: '2027-03-31' });
  });

  it('sends the other stations without the home station', () => {
    expect(toRequest(valid({ building: 'b1', otherBuildings: ['b1', 'b2'] }), false).otherBuildingIds).toEqual(['b2']);
  });

  it('sends the first contract with hours as written (only a German comma becomes a point)', () => {
    const r = toRequest(withContract({ hours: '104,00', period: 'JAHR' }), true);
    expect(r.contract).toEqual({ name: 'Teilzeit', hours: '104.00', period: 'JAHR', validFrom: TODAY });
  });

  it('never sends a contract when changing a person (that goes through "Neuer Vertrag")', () => {
    expect(toRequest(withContract({ group: 'FACHKRAFT', building: 'b1' }), false)).toMatchObject({
      group: 'FACHKRAFT',
      homeBuildingId: 'b1',
      contract: null,
    });
  });
});

describe('mapServerErrors', () => {
  it('puts each backend message next to its input and keeps the rest', () => {
    const { fields, other } = mapServerErrors([
      { field: 'name', message: 'Name fehlt' },
      { field: 'contract.hours', message: 'Stunden wie geschrieben, z. B. 40.00' },
      { field: 'homeBuildingId', message: 'Gebäude nicht gefunden' },
      { field: 'otherBuildingIds[0]', message: 'Station nicht gefunden' },
      { field: 'somethingElse', message: 'Unbekannt' },
    ]);
    expect(fields).toEqual({
      name: 'Name fehlt',
      hours: 'Stunden wie geschrieben, z. B. 40.00',
      building: 'Gebäude nicht gefunden',
      otherBuildings: 'Station nicht gefunden',
    });
    expect(other).toEqual(['Unbekannt']);
  });
});

describe('new contract for an existing person', () => {
  const current = { id: 'c1', name: 'Vollzeit', hours: '40.00', period: 'WOCHE' as const, validFrom: '2024-01-01', validTo: null };

  it('must start after the current contract starts', () => {
    expect(validateContract(withContract({ validFrom: '2024-01-01' }), current).validFrom).toBe(
      'Muss nach dem 01.01.2024 liegen (Beginn des bisherigen Vertrags)',
    );
    expect(validateContract(withContract({ validFrom: '2027-01-01' }), current)).toEqual({});
    expect(validateContract(withContract({ validFrom: '2020-01-01' }), null)).toEqual({}); // no contract yet
  });

  it('says when the current contract ends (the day before), also across months', () => {
    expect(contractHint({ validFrom: '2027-01-01' }, current)).toBe(
      '„Vollzeit“ endet am 31.12.2026. Alte Monate behalten ihre Stunden.',
    );
    expect(contractHint({ validFrom: '2028-03-01' }, current)).toContain('29.02.2028'); // leap year
    expect(contractHint({ validFrom: '2023-01-01' }, current)).toBe('');
    expect(contractHint({ validFrom: '2027-01-01' }, null)).toBe('');
  });

  it('sends hours as written', () => {
    expect(toContractRequest(withContract({ hours: '30,5', validFrom: '2027-01-01' }))).toEqual({
      name: 'Teilzeit',
      hours: '30.5',
      period: 'WOCHE',
      validFrom: '2027-01-01',
    });
  });

  it('maps the contract endpoint errors (no "contract." prefix) to the contract fields', () => {
    const { fields } = mapServerErrors(
      [
        { field: 'name', message: 'Vertragsname fehlt' },
        { field: 'hours', message: 'Stunden wie geschrieben, z. B. 40.00' },
      ],
      true,
    );
    expect(fields).toEqual({ contractName: 'Vertragsname fehlt', hours: 'Stunden wie geschrieben, z. B. 40.00' });
  });
});

describe('otherStationOptions', () => {
  const stations = [
    { id: 'b1', active: true },
    { id: 'b2', active: true },
    { id: 'b3', active: false },
  ];
  it('offers active stations except the home station', () => {
    expect(otherStationOptions(stations, 'b1', []).map((s) => s.id)).toEqual(['b2']);
    expect(otherStationOptions(stations, '', []).map((s) => s.id)).toEqual(['b1', 'b2']);
  });
  it('keeps an inactive station that is already chosen, so it is not dropped unseen', () => {
    expect(otherStationOptions(stations, 'b1', ['b3']).map((s) => s.id)).toEqual(['b2', 'b3']);
  });

describe('Aktiv ab / bis', () => {
  it('starts a new person today, open-ended; fills a stored person as stored', () => {
    expect(formValueFrom(null, TODAY)).toMatchObject({ activeFrom: TODAY, activeUntil: '' });
    const v = formValueFrom(employee({ activeFrom: '2024-01-01', activeUntil: '2027-03-31' }), TODAY);
    expect([v.activeFrom, v.activeUntil]).toEqual(['2024-01-01', '2027-03-31']);
  });

  it('requires "Aktiv ab" and no "Aktiv bis" before it (the same day is fine)', () => {
    expect(validateDates({ activeFrom: '', activeUntil: '' })).toEqual({ activeFrom: 'Aktiv ab fehlt' });
    expect(validateDates({ activeFrom: '2027-03-01', activeUntil: '2027-02-28' })).toEqual({
      activeUntil: 'Aktiv bis darf nicht vor Aktiv ab liegen',
    });
    expect(validateDates({ activeFrom: '2027-03-01', activeUntil: '2027-03-01' })).toEqual({});
    expect(validateForm(valid({ activeFrom: '' })).activeFrom).toBe('Aktiv ab fehlt');
  });

  it('knows when the dates in the form differ from the stored ones', () => {
    const e = employee({ activeFrom: '2024-01-01', activeUntil: null });
    expect(datesChanged({ activeFrom: '2024-01-01', activeUntil: '' }, e)).toBe(false);
    expect(datesChanged({ activeFrom: '2024-01-01', activeUntil: '2027-03-31' }, e)).toBe(true);
    expect(datesChanged({ activeFrom: '2024-02-01', activeUntil: '' }, e)).toBe(true);
  });

  it('maps the backend fields activeFrom / activeUntil to the inputs', () => {
    expect(mapServerErrors([{ field: 'activeUntil', message: 'x' }]).fields).toEqual({ activeUntil: 'x' });
  });
});
});
