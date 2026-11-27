import { ComponentFixture, TestBed } from '@angular/core/testing';
import { MonthGrid } from './month-grid';
import { GridPick, GridRow, monthDays, shortDate } from './month-grid-model';

describe('MonthGrid', () => {
  let fixture: ComponentFixture<MonthGrid>;
  const el = () => fixture.nativeElement as HTMLElement;
  const row: GridRow = {
    id: 'e1',
    name: 'Muster, Anna',
    sub: 'Fachkraft · AB',
    cells: new Map([
      ['2026-12-01', { code: 'F6', marks: ['AB'], selectable: true }],
      ['2026-12-02', { code: 'UR', marks: [], tone: 'absent' }],
    ]),
    extra: ['154,00'],
  };

  function render(selected: GridPick | null = null) {
    fixture = TestBed.createComponent(MonthGrid);
    fixture.componentRef.setInput('days', monthDays('2026-12', ['2026-12-25']));
    fixture.componentRef.setInput('rows', [row]);
    fixture.componentRef.setInput('extraColumns', ['Soll']);
    fixture.componentRef.setInput('selected', selected);
    fixture.detectChanges();
  }

  it('builds the days of a month with weekends and holidays', () => {
    const days = monthDays('2026-12', ['2026-12-25']);
    expect(days.length).toBe(31);
    expect(days[0]).toMatchObject({ day: 1, weekday: 'Di', weekend: false });
    expect(days[24]).toMatchObject({ holiday: true });
    expect(days[25]).toMatchObject({ weekday: 'Sa', weekend: true });
    expect(monthDays('2027-02', []).length).toBe(28);
    expect(shortDate('2026-12-18')).toBe('Fr 18.12.');
  });

  it('shows a row with name, cells and extra columns; only selectable cells are buttons', () => {
    render();
    expect(el().querySelectorAll('thead th').length).toBe(1 + 31 + 1);
    const tds = el().querySelectorAll('tbody td.day');
    expect(tds[0].querySelector('button.cell-btn')?.textContent).toContain('F6');
    expect(tds[1].querySelector('button')).toBeNull();
    expect(tds[1].classList).toContain('absent');
    expect(el().querySelector('tbody td.num')?.textContent).toContain('154,00');
  });

  it('emits the picked cell and marks it', () => {
    render();
    let picked: GridPick | undefined;
    fixture.componentInstance.pick.subscribe((p) => (picked = p));
    (el().querySelector('button.cell-btn') as HTMLButtonElement).click();
    expect(picked).toEqual({ rowId: 'e1', date: '2026-12-01' });
    render({ rowId: 'e1', date: '2026-12-01' });
    expect(el().querySelector('td.picked button')?.getAttribute('aria-pressed')).toBe('true');
  });

  it('marks locked cells and broken rules (hard red, soft amber), the message on hover and focus', async () => {
    fixture = TestBed.createComponent(MonthGrid);
    const days = monthDays('2026-12', []);
    days[6] = { ...days[6], problem: { strength: 'HARD', text: 'Testtext Tag' } };
    fixture.componentRef.setInput('days', days);
    fixture.componentRef.setInput('rows', [
      {
        id: 'e1',
        name: 'Muster, Anna',
        cells: new Map([
          ['2026-12-01', { code: 'F6', marks: ['AB'], problem: { strength: 'HARD', text: 'Testtext hart' } }],
          ['2026-12-02', { code: 'UR', marks: [], locked: true }],
          ['2026-12-03', { code: 'S1', marks: [], problem: { strength: 'SOFT', text: 'Testtext weich' } }],
        ]),
      },
    ]);
    fixture.detectChanges();
    const tds = el().querySelectorAll<HTMLElement>('tbody td.day');
    expect(tds[0].classList).toContain('hard');
    expect(tds[0].title).toBe('Harter Verstoß: Testtext hart');
    expect(tds[1].classList).toContain('locked');
    expect(tds[1].title).toBe('Fest eingetragen');
    expect(tds[1].textContent).toContain('fest eingetragen'); // for screen readers
    expect(tds[2].classList).toContain('soft');

    // keyboard: the cell can get the focus and its message shows under the grid
    const focusable = tds[2].querySelector<HTMLElement>('.cell-focus')!;
    expect(focusable.getAttribute('tabindex')).toBe('0');
    expect(focusable.getAttribute('aria-label')).toContain('Weicher Verstoß: Testtext weich');
    focusable.dispatchEvent(new FocusEvent('focusin', { bubbles: true }));
    fixture.detectChanges();
    expect(el().querySelector('.cell-note')?.textContent).toBe('Muster, Anna, Do 3.: Testtext weich');
    focusable.dispatchEvent(new FocusEvent('focusout', { bubbles: true }));
    fixture.detectChanges();
    expect(el().querySelector('.cell-note')?.textContent).toBe('');

    // mouse on the day head
    const head = el().querySelectorAll<HTMLElement>('thead th.day')[6];
    expect(head.classList).toContain('hard');
    head.dispatchEvent(new MouseEvent('mouseenter'));
    fixture.detectChanges();
    expect(el().querySelector('.cell-note')?.textContent).toBe('Mo 7.: Testtext Tag');
  });
});
