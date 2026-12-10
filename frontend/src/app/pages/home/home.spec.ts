import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { TEST_SETTINGS, provideTestSettings } from '../../testing/test-settings';
import { Home, greetingFor } from './home';

describe('Home', () => {
  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [Home],
      providers: [
        provideRouter([]),
        provideHttpClient(),
        provideHttpClientTesting(),
        provideTestSettings(),
      ],
    }).compileComponents();
  });

  /** Creates the page, answers its GET /api/me, and waits until everything is rendered. */
  async function render(
    me: object = {
      username: 'pdl.test',
      name: 'Paula Test',
      email: null,
      roles: ['PDL'],
      home: { id: 'h1', name: 'Haus Test' },
    },
  ) {
    const fixture = TestBed.createComponent(Home);
    fixture.detectChanges(); // starts the /api/me request
    TestBed.inject(HttpTestingController).expectOne(`${TEST_SETTINGS.apiUrl}/me`).flush(me);
    await fixture.whenStable();
    return fixture;
  }

  it('should greet the user by first name', async () => {
    const fixture = await render();
    expect((fixture.nativeElement as HTMLElement).querySelector('h1')?.textContent).toContain(
      ', Paula',
    );
    // no space before the comma (the heading must stay on one line in the template)
    expect((fixture.nativeElement as HTMLElement).querySelector('h1')?.textContent).not.toMatch(/\s,/);
  });

  it('should show one card per feature', async () => {
    const fixture = await render();
    const el = fixture.nativeElement as HTMLElement;
    const titles = [...el.querySelectorAll('.card h3')].map((h) => h.textContent?.trim());
    expect(titles).toEqual(['Ersatz finden', 'Regelprüfung', 'Dienstplan']);
  });

  it('shows a user with a home no setup box', async () => {
    const el = (await render()).nativeElement as HTMLElement;
    expect(el.querySelector('.setup')).toBeNull();
  });

  it('shows a login without a home its Benutzer-ID to send to the Admin, with a copy button', async () => {
    const writeText = vi.fn(() => Promise.resolve());
    Object.defineProperty(navigator, 'clipboard', { value: { writeText }, configurable: true });
    const id = 'd0000000-0000-0000-0000-000000000009';
    const fixture = await render({
      userId: id,
      username: 'neu',
      name: null,
      email: null,
      roles: ['PDL'],
      home: null,
    });
    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelector('.setup h2')?.textContent).toBe('Noch keinem Haus zugeordnet');
    expect(el.querySelector('.user-id code')?.textContent).toBe(id);
    el.querySelector<HTMLButtonElement>('.user-id button')!.click();
    await fixture.whenStable();
    fixture.detectChanges();
    expect(writeText).toHaveBeenCalledWith(id);
    expect(el.querySelector('.user-id button')?.textContent?.trim()).toBe('Kopiert');
  });

  it('points the Admin to "Häuser" instead', async () => {
    const fixture = await render({
      userId: 'x',
      username: 'admin.test',
      name: null,
      email: null,
      roles: ['ADMIN'],
      home: null,
    });
    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelector('.user-id')).toBeNull();
    expect(el.querySelector('.setup a')?.getAttribute('href')).toBe('/admin');
    expect(el.querySelector('.cards .card')).toBeNull(); // no home: no feature cards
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
