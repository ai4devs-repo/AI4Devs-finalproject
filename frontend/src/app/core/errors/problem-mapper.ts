import { HttpErrorResponse } from '@angular/common/http';

import { ProblemDetail } from '../../shared/models/problem-detail';
import { ApiError } from './api-error';

export const FORBIDDEN_MESSAGE = 'Acceso denegado';
export const NETWORK_MESSAGE =
  'No se pudo conectar con el servidor. Revisa tu conexión e inténtalo de nuevo';
export const UNEXPECTED_MESSAGE = 'Ocurrió un error inesperado';

function isProblem(body: unknown): body is ProblemDetail {
  if (typeof body !== 'object' || body === null) {
    return false;
  }
  const candidate = body as Partial<ProblemDetail>;
  return typeof candidate.code === 'string' && typeof candidate.detail === 'string';
}

function fallbackMessage(status: number, requestId: string | null): string {
  switch (status) {
    case 0:
      return NETWORK_MESSAGE;
    case 400:
      return 'La solicitud tiene datos inválidos';
    case 401:
      return 'Debes iniciar sesión';
    case 403:
      return FORBIDDEN_MESSAGE;
    case 404:
      return 'No se encontró el recurso solicitado';
    case 409:
      return 'La operación entra en conflicto con el estado actual';
    case 429:
      return 'Demasiados intentos. Inténtalo de nuevo más tarde';
    default:
      return status >= 500 && requestId
        ? `${UNEXPECTED_MESSAGE}. Código de referencia: ${requestId}`
        : UNEXPECTED_MESSAGE;
  }
}

export function toApiError(response: HttpErrorResponse): ApiError {
  const problem = isProblem(response.error) ? response.error : null;
  const requestId = problem?.requestId ?? response.headers?.get('X-Request-Id') ?? null;
  const status = response.status;

  let message: string;
  if (status === 403) {
    message = FORBIDDEN_MESSAGE;
  } else if (problem && problem.detail.trim() !== '') {
    message = problem.detail;
  } else {
    message = fallbackMessage(status, requestId);
  }

  return new ApiError(
    message,
    status,
    problem?.code ?? (status === 0 ? 'NETWORK_ERROR' : 'UNKNOWN_ERROR'),
    requestId,
    problem?.errors ?? [],
    problem?.items ?? [],
    problem,
  );
}
