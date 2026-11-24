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
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting(), provideTestSettings()],
    }).compileComponents();
  });

  /** Creates the page, answers its GET /api/me, and waits until everything is rendered. */
  async function render() {
    const fixture = TestBed.createComponent(Home);
    fixture.detectChanges(); // starts the /api/me request
    TestBed.inject(HttpTestingController)
      .expectOne(`${TEST_SETTINGS.apiUrl}/me`)
      .flush({ username: 'pdl.test', name: 'Paula Test', email: null, roles: ['PDL'] });
    await fixture.whenStable();
    return fixture;
  }

  it('should greet the user by first name', async () => {
    const fixture = await render();
    expect((fixture.nativeElement as HTMLElement).querySelector('h1')?.textContent).toContain(', Paula');
  });

  it('should show one card per feature', async () => {
    const fixture = await render();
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
