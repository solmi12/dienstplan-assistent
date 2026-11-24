import { HttpInterceptorFn } from '@angular/common/http';
import { inject } from '@angular/core';
import { from, switchMap } from 'rxjs';
import { API_URL } from './auth-config';
import { Auth } from './auth';

/** Adds "Authorization: Bearer <token>" to every call to our backend API, and only to those. */
export const authInterceptor: HttpInterceptorFn = (req, next) => {
  if (!req.url.startsWith(API_URL + '/') && req.url !== API_URL) {
    return next(req);
  }
  const auth = inject(Auth);
  return from(auth.getToken()).pipe(
    switchMap((token) => next(req.clone({ setHeaders: { Authorization: `Bearer ${token}` } }))),
  );
};
