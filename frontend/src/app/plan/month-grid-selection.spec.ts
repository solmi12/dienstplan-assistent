import { ComponentFixture, TestBed } from '@angular/core/testing';
import { MonthGrid } from './month-grid';
import { GridRow, GridSelection, isOutside, monthDays, outsideText, rangeTo, toggleDay } from './month-grid-model';

const days = monthDays('2026-12', []);

describe('selection of days (pure)', () => {
  it('toggles days of one person; another person starts anew; the last day off clears it', () => {
    let s = toggleDay(null, 'e1', '2026-12-03');
    expect(s).toEqual({ rowId: 'e1', dates: ['2026-12-03'], anchor: '2026-12-03' });
    s = toggleDay(s, 'e1', '2026-12-01');
    expect(s).toEqual({ rowId: 'e1', dates: ['2026-12-01', '2026-12-03'], anchor: '2026-12-01' });
    s = toggleDay(s, 'e1', '2026-12-03');
    expect(s?.dates).toEqual(['2026-12-01']);
    expect(toggleDay(s, 'e2', '2026-12-05')).toEqual({ rowId: 'e2', dates: ['2026-12-05'], anchor: '2026-12-05' });
    expect(toggleDay(s, 'e1', '2026-12-01')).toBeNull();
  });

  it('adds the range from the anchor, in both directions, keeping what was selected', () => {
    const s: GridSelection = { rowId: 'e1', dates: ['2026-12-10', '2026-12-20'], anchor: '2026-12-10' };
    expect(rangeTo(s, 'e1', '2026-12-12', days).dates).toEqual([
      '2026-12-10',
      '2026-12-11',
      '2026-12-12',
      '2026-12-20',
    ]);
    expect(rangeTo(s, 'e1', '2026-12-08', days).dates).toEqual([
      '2026-12-08',
      '2026-12-09',
      '2026-12-10',
      '2026-12-20',
    ]);
    expect(rangeTo(s, 'e1', '2026-12-12', days).anchor).toBe('2026-12-10');
    expect(rangeTo(s, 'e2', '2026-12-12', days)).toEqual({ rowId: 'e2', dates: ['2026-12-12'], anchor: '2026-12-12' });
    expect(rangeTo(null, 'e1', '2026-12-12', days).dates).toEqual(['2026-12-12']);
  });
});

describe('MonthGrid selection mode', () => {
  let fixture: ComponentFixture<MonthGrid>;
  const el = () => fixture.nativeElement as HTMLElement;
  const rows: GridRow[] = [
    {
      id: 'e1',
      name: 'Muster, Anna',
      cells: new Map([['2026-12-01', { code: 'F6', marks: ['AB'], selectable: true }]]),
    },
    { id: 'e2', name: 'Beispiel, Ben', cells: new Map() },
  ];

  /** Like a parent page: holds the selection the grid reports. */
  function render(selectMode: boolean) {
    fixture = TestBed.createComponent(MonthGrid);
    fixture.componentRef.setInput('days', days);
    fixture.componentRef.setInput('rows', rows);
    fixture.componentRef.setInput('selectMode', selectMode);
    fixture.componentInstance.selectionChange.subscribe((s) => {
      fixture.componentRef.setInput('selection', s);
      fixture.detectChanges();
    });
    fixture.detectChanges();
  }

  const cell = (row: number, day: number) =>
    el().querySelectorAll('tbody tr')[row].querySelectorAll<HTMLButtonElement>('button.sel-btn')[day];
  const selected = () =>
    [...el().querySelectorAll<HTMLElement>('td.in-selection button')].map((b) => b.dataset['date']);
  const key = (b: HTMLElement, k: string, shiftKey = false) =>
    b.dispatchEvent(new KeyboardEvent('keydown', { key: k, shiftKey, bubbles: true, cancelable: true }));

  it('is off by default: only pickable cells are buttons, nothing is selected', () => {
    render(false);
    expect(el().querySelectorAll('button.sel-btn').length).toBe(0);
    expect(el().querySelectorAll('button.cell-btn').length).toBe(1);
  });

  it('makes every day a toggle button, also empty days', () => {
    render(true);
    expect(el().querySelectorAll('button.sel-btn').length).toBe(2 * 31);
    expect(cell(1, 4).getAttribute('aria-label')).toBe('Beispiel, Ben, Sa 5.: leer');
    expect(cell(0, 0).getAttribute('aria-pressed')).toBe('false');
  });

  it('selects by click and shift+click, one person only', () => {
    render(true);
    cell(0, 1).click();
    cell(0, 4).dispatchEvent(new MouseEvent('click', { shiftKey: true, bubbles: true }));
    expect(selected()).toEqual(['2026-12-02', '2026-12-03', '2026-12-04', '2026-12-05']);
    expect(cell(0, 2).getAttribute('aria-pressed')).toBe('true');
    cell(0, 2).click(); // off again
    expect(selected()).toEqual(['2026-12-02', '2026-12-04', '2026-12-05']);
    cell(1, 9).click(); // another person starts anew
    expect(selected()).toEqual(['2026-12-10']);
    expect(el().querySelectorAll('tbody tr')[0].querySelector('td.in-selection')).toBeNull();
  });

  it('works with the keyboard: arrows move, Shift+arrow and Shift+Space extend, Escape clears', () => {
    render(true);
    const start = cell(0, 5);
    start.focus();
    start.click(); // Enter/Space without Shift arrive as a click
    key(start, 'ArrowRight');
    expect(document.activeElement).toBe(cell(0, 6));
    expect(selected()).toEqual(['2026-12-06']); // moving alone selects nothing
    key(cell(0, 6), 'ArrowRight', true);
    expect(document.activeElement).toBe(cell(0, 7));
    expect(selected()).toEqual(['2026-12-06', '2026-12-07', '2026-12-08']);
    key(cell(0, 7), ' ', true);
    expect(selected()).toEqual(['2026-12-06', '2026-12-07', '2026-12-08']);
    key(cell(0, 0), 'ArrowLeft'); // first day: stays
    key(cell(0, 9), 'Escape');
    expect(selected()).toEqual([]);
  });

  it('days outside "Aktiv ab / bis" are greyed out, no buttons; arrows stop at the last active day', () => {
    fixture = TestBed.createComponent(MonthGrid);
    fixture.componentRef.setInput('days', days);
    fixture.componentRef.setInput('rows', [
      { id: 'e1', name: 'Muster, Anna', cells: new Map(), active: { from: '2026-12-01', until: '2026-12-10' } },
    ]);
    fixture.componentRef.setInput('selectMode', true);
    fixture.componentInstance.selectionChange.subscribe((s) => {
      fixture.componentRef.setInput('selection', s);
      fixture.detectChanges();
    });
    fixture.detectChanges();
    expect(el().querySelectorAll('button.sel-btn').length).toBe(10);
    const outside = el().querySelectorAll<HTMLElement>('tbody td.day')[10]; // 11.12.
    expect(outside.classList).toContain('outside');
    expect(outside.title).toBe('Nicht aktiv (aktiv bis 10.12.2026)');
    expect(outside.textContent).toContain('Nicht aktiv');
    const last = cell(0, 9);
    last.focus();
    key(last, 'ArrowRight', true);
    expect(document.activeElement).toBe(last); // no further active day
    expect(selected()).toEqual([]);
  });
});

describe('active range (pure)', () => {
  it('knows the days outside and names the reason', () => {
    const r = { from: '2027-02-10', until: '2027-02-20' };
    expect([isOutside(r, '2027-02-09'), isOutside(r, '2027-02-10'), isOutside(r, '2027-02-20'), isOutside(r, '2027-02-21')]).toEqual([
      true,
      false,
      false,
      true,
    ]);
    expect(isOutside({ from: '2027-02-10', until: null }, '2099-01-01')).toBe(false);
    expect(isOutside(undefined, '2027-02-01')).toBe(false);
    expect(outsideText(r, '2027-02-01')).toBe('Nicht aktiv (aktiv ab 10.02.2027)');
    expect(outsideText(r, '2027-02-28')).toBe('Nicht aktiv (aktiv bis 20.02.2027)');
  });
});
