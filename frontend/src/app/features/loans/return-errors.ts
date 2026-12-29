import { ApiError } from '../../core/errors/api-error';

const MESSAGES: Record<string, string> = {
  RETURN_QUANTITIES_MISMATCH: 'Las unidades indicadas no coinciden con las prestadas',
  LOAN_NOT_DELIVERED: 'El préstamo no ha sido entregado. Actualiza la lista.',
  CONCURRENT_MODIFICATION:
    'El préstamo cambió mientras registrabas la devolución. Actualiza la lista e inténtalo de nuevo.',
  LOAN_NOT_FOUND: 'El préstamo ya no existe.',
  MALFORMED_REQUEST: 'La condición indicada no es válida',
  ACCESS_DENIED: 'Acceso denegado',
};

const STALE_CODES = new Set(['LOAN_NOT_DELIVERED', 'CONCURRENT_MODIFICATION', 'LOAN_NOT_FOUND']);

export interface ReturnError {
  message: string;
  /** Detalle por campo (p. ej. "La observación es obligatoria"). */
  details: string[];
  /** Si es true conviene ofrecer actualizar la lista. */
  stale: boolean;
}

/** Traduce un error del backend al español para la pantalla de devoluciones. */
export function toReturnError(err: unknown): ReturnError {
  if (!(err instanceof ApiError)) {
    return { message: 'No se pudo registrar la devolución', details: [], stale: false };
  }
  if (err.code === 'VALIDATION_ERROR') {
    return {
      message: 'Revisa los datos de la devolución',
      details: err.fieldErrors.map((f) => f.message),
      stale: false,
    };
  }
  return {
    message: MESSAGES[err.code] ?? err.message,
    details: [],
    stale: STALE_CODES.has(err.code),
  };
}
