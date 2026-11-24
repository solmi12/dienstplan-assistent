import { HttpInterceptorFn } from '@angular/common/http';
import { inject } from '@angular/core';
import { from, switchMap } from 'rxjs';
import { APP_SETTINGS } from '../settings';
import { Auth } from './auth';

/** Adds "Authorization: Bearer <token>" to every call to our backend API, and only to those. */
export const authInterceptor: HttpInterceptorFn = (req, next) => {
  const { apiUrl } = inject(APP_SETTINGS);
  if (!req.url.startsWith(apiUrl + '/') && req.url !== apiUrl) {
    return next(req);
  }
  const auth = inject(Auth);
  return from(auth.getToken()).pipe(
    switchMap((token) => next(req.clone({ setHeaders: { Authorization: `Bearer ${token}` } }))),
  );
};
