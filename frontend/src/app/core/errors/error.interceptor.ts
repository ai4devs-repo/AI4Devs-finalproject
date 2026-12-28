import { HttpErrorResponse, HttpInterceptorFn } from '@angular/common/http';
import { catchError, throwError } from 'rxjs';

import { ApiError } from './api-error';
import { toApiError } from './problem-mapper';

/**
 * Traduce los errores HTTP (ProblemDetail del backend) a `ApiError` con mensaje en español.
 * Decide por `code` y muestra `detail` tal cual (plan técnico 3.3, regla 6).
 * La renovación y el cierre de sesión ante 401 los gestionará `authInterceptor` (PLAB-50).
 */
export const errorInterceptor: HttpInterceptorFn = (req, next) =>
  next(req).pipe(
    catchError((error: unknown) => {
      if (error instanceof ApiError) {
        return throwError(() => error);
      }
      if (error instanceof HttpErrorResponse) {
        return throwError(() => toApiError(error));
      }
      return throwError(() => error);
    }),
  );
