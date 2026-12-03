import { provideRouter } from '@angular/router';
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

  describe('station column', () => {
    const stations = [
      { id: 'b1', code: 'AB', name: 'Altbau' },
      { id: 'b2', code: 'NB', name: 'Neubau' },
    ];
    let picks: { rowId: string; buildingId: string | null }[];

    beforeEach(() => TestBed.configureTestingModule({ providers: [provideRouter([])] }));

    function renderStations(options: typeof stations | null, station: string | null = 'AB') {
      fixture = TestBed.createComponent(MonthGrid);
      fixture.componentRef.setInput('days', monthDays('2026-12', []));
      fixture.componentRef.setInput('rows', [{ ...row, station }]);
      fixture.componentRef.setInput('stationColumn', true);
      fixture.componentRef.setInput('stationOptions', options);
      picks = [];
      fixture.componentInstance.stationChange.subscribe((p) => picks.push(p));
      fixture.detectChanges();
    }
    const btn = () => el().querySelector<HTMLButtonElement>('button.station-btn')!;
    const opts = () => [...el().querySelectorAll<HTMLButtonElement>('.station-pop button')];

    it('is read-only text without options, "–" when the person has none', () => {
      renderStations(null, null);
      expect(el().querySelector('thead .p-row strong')?.textContent).toBe('Station');
      expect(btn()).toBeNull();
      expect(el().querySelector('.station-text')?.textContent?.trim()).toBe('–');
    });

    it('opens a list of stations in the cell, picks one, and gives the focus back', () => {
      renderStations(stations);
      expect(btn().getAttribute('aria-label')).toBe('Stammstation von Muster, Anna: AB, ändern');
      btn().click();
      fixture.detectChanges();
      expect(btn().getAttribute('aria-expanded')).toBe('true');
      expect(opts().map((b) => b.textContent?.replace(/\s+/g, ' ').trim())).toEqual([
        'AB Altbau',
        'NB Neubau',
        'Keine Stammstation',
        'Abbrechen',
      ]);
      expect(opts()[0].getAttribute('aria-pressed')).toBe('true');
      opts()[1].click();
      fixture.detectChanges();
      expect(picks).toEqual([{ rowId: 'e1', buildingId: 'b2' }]);
      expect(el().querySelector('.station-pop')).toBeNull();
      expect(document.activeElement).toBe(btn());
    });

    it('offers no "Keine Stammstation" when there is none; Escape closes without a pick', () => {
      renderStations(stations, null);
      expect(btn().classList).toContain('empty');
      btn().click();
      fixture.detectChanges();
      expect(opts().map((b) => b.textContent?.trim())).not.toContain('Keine Stammstation');
      opts()[0].dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
      fixture.detectChanges();
      expect(el().querySelector('.station-pop')).toBeNull();
      expect(picks).toEqual([]);
    });

    it('closes with Escape also when the focus is still on the station button', () => {
      renderStations(stations);
      btn().focus();
      btn().click();
      fixture.detectChanges();
      btn().dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
      fixture.detectChanges();
      expect(el().querySelector('.station-pop')).toBeNull();
      expect(picks).toEqual([]);
    });

    it('says how to add stations when the home has none', () => {
      renderStations([], null);
      btn().click();
      fixture.detectChanges();
      expect(el().querySelector('.st-none')?.textContent).toContain('Noch keine Station angelegt.');
      expect(el().querySelector('.st-none a')?.getAttribute('href')).toBe('/regeln/stationen');
    });
  });
});
