import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { MonthMark, MonthPicker, markText } from './month-picker';

@Component({
  imports: [MonthPicker],
  template: `<app-month-picker
    [value]="value()"
    [marks]="marks"
    today="2026-11"
    (pick)="picked.push($event)"
  />`,
})
class Host {
  readonly value = signal('2026-12');
  readonly marks: Record<string, MonthMark> = { '2026-12': 'PLANNING', '2026-11': 'CHOSEN' };
  readonly picked: string[] = [];
}

describe('MonthPicker', () => {
  let fixture: ComponentFixture<Host>;
  const el = () => fixture.nativeElement as HTMLElement;
  const toggle = () => el().querySelector<HTMLButtonElement>('button.toggle')!;
  const month = (m: string) =>
    el().querySelector<HTMLButtonElement>(`button.month[data-month="${m}"]`)!;
  const year = () => el().querySelector('.year .y')?.textContent?.trim();

  beforeEach(() => {
    fixture = TestBed.createComponent(Host);
    fixture.detectChanges();
  });

  function open() {
    toggle().click();
    fixture.detectChanges();
  }

  it('shows the chosen month with its mark; the panel is closed', () => {
    expect(toggle().querySelector('.value')?.textContent).toBe('Dezember 2026');
    expect(toggle().querySelector('.mark')?.textContent).toBe('in Planung');
    expect(toggle().getAttribute('aria-expanded')).toBe('false');
    expect(el().querySelector('.panel')).toBeNull();
    expect(markText('CHOSEN')).toBe('importiert');
    expect(markText(undefined)).toBe('');
  });

  it('opens on the year of the value, marks months with a plan, the current and the chosen one', () => {
    open();
    expect(year()).toBe('2026');
    expect(el().querySelectorAll('button.month')).toHaveLength(12);
    expect(month('2026-12').classList).toContain('on');
    expect(month('2026-12').getAttribute('aria-pressed')).toBe('true');
    expect(month('2026-11').classList).toContain('today');
    expect(month('2026-11').getAttribute('aria-label')).toBe('November 2026, importiert');
    expect(month('2026-12').textContent).toContain('in Planung');
    expect(month('2026-10').getAttribute('data-mark')).toBeNull();
  });

  it('browsing years keeps the chosen month; the panel opens again on its year', () => {
    open();
    const next = el().querySelector<HTMLButtonElement>('.year .arrow:last-child')!;
    next.click();
    next.click();
    fixture.detectChanges();
    expect(year()).toBe('2028');
    expect(el().querySelector('button.month.on')).toBeNull(); // Dezember 2026 is not in 2028
    expect(toggle().querySelector('.value')?.textContent).toBe('Dezember 2026');
    toggle().click(); // close without picking
    fixture.detectChanges();
    open();
    expect(year()).toBe('2026');
    expect(month('2026-12').classList).toContain('on');
    expect(fixture.componentInstance.picked).toEqual([]);
  });

  it('picks any month of any year and closes', () => {
    open();
    el().querySelector<HTMLButtonElement>('.year .arrow:last-child')!.click();
    fixture.detectChanges();
    expect(year()).toBe('2027');
    month('2027-03').click();
    fixture.detectChanges();
    expect(fixture.componentInstance.picked).toEqual(['2027-03']);
    expect(el().querySelector('.panel')).toBeNull();
    expect(document.activeElement).toBe(toggle());

    open();
    el().querySelector<HTMLButtonElement>('.year .arrow')!.click();
    el().querySelector<HTMLButtonElement>('.year .arrow')!.click();
    fixture.detectChanges();
    month('2024-01').click();
    expect(fixture.componentInstance.picked).toEqual(['2027-03', '2024-01']);
  });

  it('moves between months with the arrow keys (3 per row) and closes with Escape', () => {
    open();
    month('2026-05').focus();
    month('2026-05').dispatchEvent(
      new KeyboardEvent('keydown', { key: 'ArrowDown', bubbles: true }),
    );
    expect(document.activeElement).toBe(month('2026-08'));
    month('2026-08').dispatchEvent(
      new KeyboardEvent('keydown', { key: 'ArrowLeft', bubbles: true }),
    );
    expect(document.activeElement).toBe(month('2026-07'));
    month('2026-01').focus();
    month('2026-01').dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowUp', bubbles: true }));
    expect(document.activeElement).toBe(month('2026-01')); // no row above
    month('2026-01').dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
    fixture.detectChanges();
    expect(el().querySelector('.panel')).toBeNull();
    expect(fixture.componentInstance.picked).toEqual([]);
  });

  it('opens on the year of a new value', () => {
    fixture.componentInstance.value.set('2029-02');
    fixture.detectChanges();
    open();
    expect(year()).toBe('2029');
    expect(month('2029-02').classList).toContain('on');
  });
});
