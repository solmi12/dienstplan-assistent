import { HttpClient, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { firstValueFrom } from 'rxjs';
import { Auth } from './auth';
import { API_URL } from './auth-config';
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
      ],
    });
    http = TestBed.inject(HttpClient);
    httpMock = TestBed.inject(HttpTestingController);
  });

  afterEach(() => httpMock.verify());

  it('adds the bearer token to backend API calls', async () => {
    const response = firstValueFrom(http.get(`${API_URL}/me`));
    await Promise.resolve(); // let the token promise resolve
    const req = httpMock.expectOne(`${API_URL}/me`);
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
    const lookAlike = `${API_URL}-evil.example/x`;
    const response = firstValueFrom(http.get(lookAlike));
    const req = httpMock.expectOne(lookAlike);
    expect(req.request.headers.has('Authorization')).toBe(false);
    req.flush({});
    await response;
  });
});
