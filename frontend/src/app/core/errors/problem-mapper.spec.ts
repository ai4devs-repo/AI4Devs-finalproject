import { HttpErrorResponse, HttpHeaders } from '@angular/common/http';

import { ProblemDetail } from '../../shared/models/problem-detail';
import { toApiError } from './problem-mapper';

function problem(overrides: Partial<ProblemDetail>): ProblemDetail {
  return {
    type: 'https://prestalab/errors/x',
    title: 't',
    status: 400,
    detail: 'Detalle',
    instance: '/api/x',
    code: 'X',
    requestId: 'req-1',
    timestamp: '2026-11-10T09:05:00-05:00',
    ...overrides,
  };
}

describe('toApiError', () => {
  it('muestra detail tal cual y conserva code, errors e items', () => {
    const body = problem({
      status: 409,
      code: 'INSUFFICIENT_UNITS',
      detail: 'No hay unidades suficientes',
      items: [{ equipmentId: 3, available: 1 }],
      errors: [{ field: 'email', message: 'Usa tu correo institucional' }],
    });
    const error = toApiError(new HttpErrorResponse({ status: 409, error: body }));
    expect(error.message).toBe('No hay unidades suficientes');
    expect(error.code).toBe('INSUFFICIENT_UNITS');
    expect(error.items[0].available).toBe(1);
    expect(error.fieldErrors[0].field).toBe('email');
    expect(error.requestId).toBe('req-1');
  });

  it('responde "Acceso denegado" en cualquier 403', () => {
    const error = toApiError(
      new HttpErrorResponse({
        status: 403,
        error: problem({ status: 403, code: 'ACCESS_DENIED', detail: 'Otro texto' }),
      }),
    );
    expect(error.message).toBe('Acceso denegado');
  });

  it('mantiene el código de referencia del 500', () => {
    const detail = 'Ocurrió un error inesperado. Código de referencia: req-9';
    const error = toApiError(
      new HttpErrorResponse({
        status: 500,
        error: problem({ status: 500, code: 'INTERNAL_ERROR', detail, requestId: 'req-9' }),
      }),
    );
    expect(error.message).toBe(detail);
  });

  it('compone el código de referencia con X-Request-Id si el cuerpo no es ProblemDetail', () => {
    const error = toApiError(
      new HttpErrorResponse({
        status: 500,
        error: '<html>',
        headers: new HttpHeaders({ 'X-Request-Id': 'abc' }),
      }),
    );
    expect(error.message).toBe('Ocurrió un error inesperado. Código de referencia: abc');
    expect(error.code).toBe('UNKNOWN_ERROR');
  });

  it('informa de falta de conexión con estado 0', () => {
    const error = toApiError(new HttpErrorResponse({ status: 0 }));
    expect(error.code).toBe('NETWORK_ERROR');
    expect(error.message).toContain('No se pudo conectar');
  });

  it('usa mensajes genéricos en español para 401, 404 y 429 sin cuerpo', () => {
    expect(toApiError(new HttpErrorResponse({ status: 401 })).message).toBe('Debes iniciar sesión');
    expect(toApiError(new HttpErrorResponse({ status: 404 })).message).toBe(
      'No se encontró el recurso solicitado',
    );
    expect(toApiError(new HttpErrorResponse({ status: 429 })).message).toContain(
      'Demasiados intentos',
    );
  });
});
