import { employee } from '../testing/test-employees';
import { EmployeeFormValue, formValueFrom, mapServerErrors, toRequest, validateForm } from './employee-form-model';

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
      contract: null,
    });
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
      { field: 'somethingElse', message: 'Unbekannt' },
    ]);
    expect(fields).toEqual({
      name: 'Name fehlt',
      hours: 'Stunden wie geschrieben, z. B. 40.00',
      building: 'Gebäude nicht gefunden',
    });
    expect(other).toEqual(['Unbekannt']);
  });
});
