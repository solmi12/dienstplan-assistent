import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ApplicationRef } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { TEST_SETTINGS, provideTestSettings } from '../testing/test-settings';
import { CurrentUser, Me, displayName, initials, roleLabel } from './current-user';

describe('CurrentUser', () => {
  let httpMock: HttpTestingController;
  let user: CurrentUser;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting(), provideTestSettings()],
    });
    httpMock = TestBed.inject(HttpTestingController);
    user = TestBed.inject(CurrentUser);
    TestBed.tick(); // start the /api/me request
  });

  it('loads the user from GET /api/me', async () => {
    expect(user.isLoading()).toBe(true);
    httpMock.expectOne(`${TEST_SETTINGS.apiUrl}/me`).flush({
      username: 'pdl.test',
      name: 'Paula Test',
      email: null,
      roles: ['PDL'],
      home: { id: 'h1', name: 'Haus Sonnenhof' },
    } satisfies Me);
    await TestBed.inject(ApplicationRef).whenStable();

    expect(user.isLoading()).toBe(false);
    expect(user.name()).toBe('Paula Test');
    expect(user.firstName()).toBe('Paula');
    expect(user.initials()).toBe('PT');
    expect(user.role()).toBe('Pflegedienstleitung');
    expect(user.homeName()).toBe('Haus Sonnenhof');
  });

  it('has no home name for users without a home', async () => {
    httpMock.expectOne(`${TEST_SETTINGS.apiUrl}/me`).flush({ username: 'admin.test', name: null, email: null, roles: ['ADMIN'], home: null });
    await TestBed.inject(ApplicationRef).whenStable();
    expect(user.homeName()).toBe('');
  });

  it('reports an error when the backend is not reachable', async () => {
    httpMock.expectOne(`${TEST_SETTINGS.apiUrl}/me`).flush('down', { status: 503, statusText: 'Service Unavailable' });
    await TestBed.inject(ApplicationRef).whenStable();
    expect(user.hasError()).toBe(true);
  });
});

describe('user display helpers', () => {
  it('uses the username when the token has no name', () => {
    expect(displayName({ username: 'wbl.test', name: null, email: null, roles: [] })).toBe('wbl.test');
    expect(displayName({ username: 'wbl.test', name: '  ', email: null, roles: [] })).toBe('wbl.test');
  });

  it('builds at most two initials', () => {
    expect(initials('Paula Maria Test')).toBe('PM');
    expect(initials('wbl.test')).toBe('WT');
    expect(initials('')).toBe('');
  });

  it('shows the most important role', () => {
    expect(roleLabel(['MITARBEITER', 'PDL'])).toBe('Pflegedienstleitung');
    expect(roleLabel(['WBL'])).toBe('Wohnbereichsleitung');
    expect(roleLabel(['offline_access'])).toBe('');
  });
});
