import { ApiError } from '../../core/errors/api-error';

// Textos literales de HU-06 (docs/historias-de-usuario.md) más la acción a seguir cuando aplica.
const MESSAGES: Record<string, string> = {
  LOAN_NOT_APPROVED: 'Solo se entregan préstamos aprobados. Actualiza la lista.',
  LOAN_NOT_STARTED: 'El préstamo aún no inicia',
  // Texto de la historia (antes de las 8:00 AM) y, provisionalmente, de 5:01 PM a 7:59 AM (P-E2-4).
  SERVICE_NOT_STARTED: 'El servicio inicia a las 8:00 AM',
  CONCURRENT_MODIFICATION:
    'El préstamo cambió mientras lo entregabas. Actualiza la lista e inténtalo de nuevo.',
  LOAN_NOT_FOUND: 'El préstamo ya no existe.',
  ACCESS_DENIED: 'Acceso denegado',
};

const STALE_CODES = new Set(['LOAN_NOT_APPROVED', 'CONCURRENT_MODIFICATION', 'LOAN_NOT_FOUND']);

export interface DeliveryError {
  message: string;
  /** Detalle por equipo cuando faltan unidades. */
  shortages: string[];
  /** Si es true conviene ofrecer actualizar la lista. */
  stale: boolean;
}

/** Traduce un error del backend al español para la pantalla de entregas. */
export function toDeliveryError(err: unknown): DeliveryError {
  if (!(err instanceof ApiError)) {
    return { message: 'No se pudo registrar la entrega', shortages: [], stale: false };
  }
  const insufficient = err.code === 'INSUFFICIENT_UNITS';
  const shortages = insufficient
    ? err.items.map(
        (i) =>
          `${i.name ?? 'Equipo ' + i.equipmentId}: pide ${i.requested ?? '?'} y hay ${i.available} disponibles`,
      )
    : [];
  const message = insufficient
    ? 'Unidades insuficientes'
    : (MESSAGES[err.code] ?? err.message);
  return { message, shortages, stale: STALE_CODES.has(err.code) };
}
