import {
  Layout,
  cellRoles,
  columnIndex,
  columnLetter,
  draftFrom,
  fillFromCell,
  nextTarget,
  toLayout,
  validateLayout,
} from './import-layout';

describe('import layout', () => {
  const found: Layout = {
    sheet: 'Plan',
    dayHeaderRow: 3,
    firstDayColumn: 'D',
    weekdayRow: null,
    nameColumn: 'B',
    firstPersonRow: 4,
    lastPersonRow: null,
    rowsPerPerson: 1,
    title: null,
    contract: { column: 'C', row: null },
    soll: null,
    saldoVm: null,
    ist: null,
    saldo: null,
  };

  it('turns column letters into indexes and back, as Excel counts them', () => {
    expect(columnIndex('A')).toBe(0);
    expect(columnIndex('af')).toBe(31);
    expect(columnIndex(' B ')).toBe(1);
    expect(columnIndex('1')).toBe(-1);
    expect(columnLetter(0)).toBe('A');
    expect(columnLetter(25)).toBe('Z');
    expect(columnLetter(27)).toBe('AB');
  });

  it('starts the form from the layout the app found and sends it back unchanged', () => {
    const d = draftFrom(found, 'Plan');
    expect(d.plain.dayHeaderRow).toBe('3');
    expect(d.values.contract).toEqual({ column: 'C', row: '' });
    expect(validateLayout(d)).toEqual({});
    expect(toLayout(d)).toEqual(found);
  });

  it('asks for the required fields, with the backend’s field names', () => {
    const d = draftFrom(null, 'Plan');
    expect(d.sheet).toBe('Plan');
    expect(validateLayout(d)).toEqual({
      'layout.dayHeaderRow': 'Bitte angeben',
      'layout.firstDayColumn': 'Bitte angeben',
      'layout.nameColumn': 'Bitte angeben',
      'layout.firstPersonRow': 'Bitte angeben',
    });
  });

  it('checks rows, columns and the rows of a person value', () => {
    const d = draftFrom(found, 'Plan');
    d.plain.nameColumn = '1';
    d.plain.rowsPerPerson = '11';
    d.values.soll = { column: 'E', row: '' };
    d.values.ist = { column: '', row: '2' };
    expect(validateLayout(d)).toEqual({
      'layout.nameColumn': 'Eine Spalte wie A, B oder AF',
      'layout.rowsPerPerson': '1 bis 10',
      'layout.soll.row': 'Zeile fehlt (1 = Zeile mit dem Namen)',
      'layout.ist.column': 'Spalte fehlt',
    });
  });

  it('fills day 1 and the first name from one click each, then goes to the next empty step', () => {
    let d = draftFrom(null, 'Plan');
    expect(nextTarget(d, null)).toBe('day1');
    d = fillFromCell(d, 'day1', 2, 3);
    expect(d.plain.dayHeaderRow).toBe('3');
    expect(d.plain.firstDayColumn).toBe('D');
    expect(nextTarget(d, 'day1')).toBe('firstName');
    d = fillFromCell(d, 'firstName', 3, 1);
    expect(d.plain.nameColumn).toBe('B');
    expect(d.plain.firstPersonRow).toBe('4');
    expect(nextTarget(d, 'firstName')).toBe('secondName');
    // the second name 1 row lower: one row per person (empty = standard layout blocks, would swallow her)
    d = fillFromCell(d, 'secondName', 4, 1);
    expect(d.plain.rowsPerPerson).toBe('1');
    expect(nextTarget(d, 'secondName')).toBe('weekdayRow');
    // above the first person: nothing changes
    expect(fillFromCell(d, 'secondName', 1, 1)).toBe(d);
  });

  it('counts a value’s row from the person’s name row, within one person', () => {
    let d = draftFrom(found, 'Plan');
    d.plain.rowsPerPerson = '3';
    // row 9 (index 8) is the 2nd row of the 2nd person (rows 4-6, 7-9)
    d = fillFromCell(d, 'soll', 7, 4);
    expect(d.values.soll).toEqual({ column: 'E', row: '2' });
    // above the first person: column only
    d = fillFromCell(d, 'ist', 0, 5);
    expect(d.values.ist).toEqual({ column: 'F', row: '' });
  });

  it('takes a separate first-name column: by click or typed, checked, sent only when set', () => {
    let d = draftFrom(found, 'Plan');
    expect(nextTarget(d, 'saldo')).toBeNull(); // never asked by itself
    d = fillFromCell(d, 'firstNameColumn', 5, 0);
    expect(d.plain.firstNameColumn).toBe('A');
    expect(validateLayout(d)).toEqual({});
    expect(toLayout(d).firstNameColumn).toBe('A');
    expect(cellRoles(d, 6, 10).get('4:0')).toBe('names');

    d = { ...d, plain: { ...d.plain, firstNameColumn: 'b' } };
    expect(validateLayout(d)['layout.firstNameColumn']).toBe(
      'Eine andere Spalte als die Namen (Nachname)',
    );
    d = { ...d, plain: { ...d.plain, firstNameColumn: 'D' } };
    expect(validateLayout(d)['layout.firstNameColumn']).toBe('Eine andere Spalte als Tag 1');
    d = { ...d, plain: { ...d.plain, firstNameColumn: '7' } };
    expect(validateLayout(d)['layout.firstNameColumn']).toBe('Eine Spalte wie A, B oder AF');

    d = { ...d, plain: { ...d.plain, firstNameColumn: '' } };
    expect('firstNameColumn' in toLayout(d)).toBe(false);
  });

  it('marks the cells the layout points at', () => {
    const roles = cellRoles(draftFrom(found, 'Plan'), 6, 8);
    expect(roles.get('2:3')).toBe('day1');
    expect(roles.get('2:7')).toBe('days');
    expect(roles.get('3:1')).toBe('firstName');
    expect(roles.get('4:1')).toBe('names');
    expect(roles.get('4:2')).toBe('value'); // contract of the 2nd person
    expect(roles.has('0:0')).toBe(false);
  });
});
