import { ApiError } from '../../core/errors/api-error';

// Los textos empiezan por el mensaje literal que fija HU-05a (docs/historias-de-usuario.md) y añaden la acción a seguir.
const MESSAGES: Record<string, string> = {
  LOAN_NOT_PENDING:
    'Solo se resuelven solicitudes pendientes. La solicitud ya fue resuelta por otra persona; actualiza la bandeja.',
  LOAN_ALREADY_ENDED: 'La solicitud ya terminó: su fecha fin ya pasó y no se puede aprobar.',
  LOAN_ALREADY_STARTED: 'La solicitud ya inició: su fecha de inicio ya pasó y no se puede aprobar.',
  OUTSIDE_APPROVAL_HOURS: 'Las aprobaciones se hacen de 8:00 AM a 5:00 PM.',
  EQUIPMENT_UNAVAILABLE:
    'Equipo no disponible: algún equipo de la solicitud está en mantenimiento o ya no existe.',
  CONCURRENT_MODIFICATION:
    'La solicitud cambió mientras la revisabas. Actualiza la bandeja e inténtalo de nuevo.',
  LOAN_NOT_FOUND: 'La solicitud ya no existe.',
};

/** Códigos tras los cuales la bandeja debe recargarse porque el estado cambió. */
const STALE_CODES = new Set([
  'LOAN_NOT_PENDING',
  'LOAN_ALREADY_ENDED',
  'LOAN_ALREADY_STARTED',
  'CONCURRENT_MODIFICATION',
  'LOAN_NOT_FOUND',
]);

export interface InboxActionError {
  message: string;
  /** Detalle por equipo cuando faltan unidades. */
  shortages: string[];
  /** Si es true conviene ofrecer actualizar la lista. */
  stale: boolean;
  /** Mensaje del campo `reason` (solo rechazo). */
  reasonError: string | null;
}

/** Traduce un error del backend a un mensaje claro en español para la bandeja. */
export function toInboxActionError(err: unknown): InboxActionError {
  if (!(err instanceof ApiError)) {
    return {
      message: 'No se pudo completar la acción',
      shortages: [],
      stale: false,
      reasonError: null,
    };
  }
  const shortages =
    err.code === 'INSUFFICIENT_UNITS'
      ? err.items.map(
          (i) =>
            `${i.name ?? 'Equipo ' + i.equipmentId}: pide ${i.requested ?? '?'} y hay ${i.available} disponibles`,
        )
      : [];
  const reasonError = err.fieldErrors.find((f) => f.field === 'reason')?.message ?? null;
  const message =
    err.code === 'INSUFFICIENT_UNITS'
      ? 'Unidades insuficientes para aprobar la solicitud.'
      : (MESSAGES[err.code] ?? err.message);
  return { message, shortages, stale: STALE_CODES.has(err.code), reasonError };
}
