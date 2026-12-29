import {
  HttpErrorResponse,
  HttpEvent,
  HttpHandlerFn,
  HttpInterceptorFn,
  HttpRequest,
} from '@angular/common/http';
import { inject } from '@angular/core';
import { Router } from '@angular/router';
import { Observable, catchError, switchMap, throwError } from 'rxjs';

import { environment } from '../../../environments/environment';
import { ApiError } from '../errors/api-error';
import { BACKGROUND_REQUEST } from '../api/background-request';
import { AuthService } from './auth.service';

const PUBLIC_PATHS = ['/auth/login', '/auth/register', '/auth/refresh', '/auth/logout'].map(
  (path) => `${environment.apiUrl}${path}`,
);
const SESSION_CODES = ['SESSION_EXPIRED', 'SESSION_REPLACED', 'SESSION_INVALIDATED'];

function isApiRequest(url: string): boolean {
  return url === environment.apiUrl || url.startsWith(`${environment.apiUrl}/`);
}

function isPublic(url: string): boolean {
  return PUBLIC_PATHS.some((path) => url === path || url.startsWith(`${path}?`));
}

function problemOf(error: HttpErrorResponse): { code: string | null; detail: string | null } {
  const body: unknown = error.error;
  if (typeof body !== 'object' || body === null) {
    return { code: null, detail: null };
  }
  const { code, detail } = body as { code?: unknown; detail?: unknown };
  return {
    code: typeof code === 'string' ? code : null,
    detail: typeof detail === 'string' && detail.trim() !== '' ? detail : null,
  };
}

/**
 * Agrega el Bearer. Ante 401: si el código indica sesión terminada (SESSION_*), cierra la sesión
 * local sin renovar; en otro caso intenta una única renovación y reintenta la petición una vez.
 * Va después de `errorInterceptor`, así que ve el `HttpErrorResponse` original.
 */
export const authInterceptor: HttpInterceptorFn = (req, next) => {
  if (!isApiRequest(req.url) || isPublic(req.url)) {
    return next(req);
  }
  const auth = inject(AuthService);
  const router = inject(Router);

  const withToken = (request: HttpRequest<unknown>): HttpRequest<unknown> => {
    const token = auth.accessToken();
    return token ? request.clone({ setHeaders: { Authorization: `Bearer ${token}` } }) : request;
  };

  const endSession = (message: string | null): void => {
    auth.clearSession(message);
    if (!router.url.startsWith('/login')) {
      void router.navigate(['/login']);
    }
  };

  const retryAfterRefresh = (next$: HttpHandlerFn): Observable<HttpEvent<unknown>> =>
    auth.refresh().pipe(
      catchError((refreshError: unknown) => {
        const detail =
          refreshError instanceof ApiError
            ? refreshError.message
            : refreshError instanceof HttpErrorResponse
              ? problemOf(refreshError).detail
              : null;
        endSession(detail);
        return throwError(() => refreshError);
      }),
      switchMap(() =>
        next$(withToken(req)).pipe(
          catchError((retryError: unknown) => {
            if (retryError instanceof HttpErrorResponse && retryError.status === 401) {
              endSession(problemOf(retryError).detail);
            }
            return throwError(() => retryError);
          }),
        ),
      ),
    );

  const background = req.context.get(BACKGROUND_REQUEST);

  return next(withToken(req)).pipe(
    catchError((error: unknown) => {
      if (background || !(error instanceof HttpErrorResponse) || error.status !== 401) {
        return throwError(() => error);
      }
      const { code, detail } = problemOf(error);
      if (code !== null && SESSION_CODES.includes(code)) {
        endSession(detail);
        return throwError(() => error);
      }
      return retryAfterRefresh(next);
    }),
  );
};
