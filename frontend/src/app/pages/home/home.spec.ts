import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { Home, greetingFor } from './home';

describe('Home', () => {
  it('should show one card per feature', async () => {
    await TestBed.configureTestingModule({
      imports: [Home],
      providers: [provideRouter([])],
    }).compileComponents();
    const fixture = TestBed.createComponent(Home);
    await fixture.whenStable();
    const el = fixture.nativeElement as HTMLElement;
    const titles = [...el.querySelectorAll('.card h3')].map((h) => h.textContent?.trim());
    expect(titles).toEqual(['Ersatz finden', 'Regelprüfung', 'Dienstplan']);
  });
});

describe('greetingFor', () => {
  const at = (hour: number) => new Date(2026, 0, 1, hour);

  it('greets by time of day', () => {
    expect(greetingFor(at(7))).toBe('Guten Morgen');
    expect(greetingFor(at(11))).toBe('Guten Tag');
    expect(greetingFor(at(17))).toBe('Guten Tag');
    expect(greetingFor(at(18))).toBe('Guten Abend');
  });
});
