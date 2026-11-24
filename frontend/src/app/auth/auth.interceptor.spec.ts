import { HttpClient, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { firstValueFrom } from 'rxjs';
import { Auth } from './auth';
import { TEST_SETTINGS, provideTestSettings } from '../testing/test-settings';
import { authInterceptor } from './auth.interceptor';

describe('authInterceptor', () => {
  let http: HttpClient;
  let httpMock: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        { provide: Auth, useValue: { getToken: () => Promise.resolve('test-token') } },
        provideHttpClient(withInterceptors([authInterceptor])),
        provideHttpClientTesting(),
        provideTestSettings(),
      ],
    });
    http = TestBed.inject(HttpClient);
    httpMock = TestBed.inject(HttpTestingController);
  });

  afterEach(() => httpMock.verify());

  it('adds the bearer token to backend API calls', async () => {
    const response = firstValueFrom(http.get(`${TEST_SETTINGS.apiUrl}/me`));
    await Promise.resolve(); // let the token promise resolve
    const req = httpMock.expectOne(`${TEST_SETTINGS.apiUrl}/me`);
    expect(req.request.headers.get('Authorization')).toBe('Bearer test-token');
    req.flush({});
    await response;
  });

  it('does not send the token to other servers', async () => {
    const response = firstValueFrom(http.get('https://example.org/data'));
    const req = httpMock.expectOne('https://example.org/data');
    expect(req.request.headers.has('Authorization')).toBe(false);
    req.flush({});
    await response;
  });

  it('does not send the token to a look-alike URL', async () => {
    const lookAlike = `${TEST_SETTINGS.apiUrl}-evil.example/x`;
    const response = firstValueFrom(http.get(lookAlike));
    const req = httpMock.expectOne(lookAlike);
    expect(req.request.headers.has('Authorization')).toBe(false);
    req.flush({});
    await response;
  });
});
