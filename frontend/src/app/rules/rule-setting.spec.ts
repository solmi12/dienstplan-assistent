import { differsFromLaw, hoursText, strengthText, usesStaffingNumbers } from './rule-setting';

describe('rule setting helpers', () => {
  it('describes hard and soft rules', () => {
    expect(strengthText({ strength: 'HARD', weight: null })).toBe('Hart');
    expect(strengthText({ strength: 'SOFT', weight: 3 })).toBe('Weich · Gewicht 3');
    expect(strengthText({ strength: null, weight: null })).toBe('');
  });

  it('shows hours as sent, German style', () => {
    expect(hoursText(11)).toBe('11 h');
    expect(hoursText(10.5)).toBe('10,5 h');
    expect(hoursText(null)).toBe('');
  });

  it('notices a number other than the law, in either direction', () => {
    expect(differsFromLaw({ hours: 11, lawHours: 11 })).toBe(false);
    expect(differsFromLaw({ hours: 12, lawHours: 11 })).toBe(true);
    expect(differsFromLaw({ hours: 9, lawHours: 10 })).toBe(true);
    expect(differsFromLaw({ hours: null, lawHours: null })).toBe(false);
  });

  it('knows which rules take their numbers from "Besetzung"', () => {
    expect(usesStaffingNumbers('MIN_STAFF')).toBe(true);
    expect(usesStaffingNumbers('MIN_FACHKRAFT')).toBe(true);
    expect(usesStaffingNumbers('REST_TIME')).toBe(false);
  });
});
