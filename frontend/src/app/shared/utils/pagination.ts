import { PageResponse } from '../models/page-response';

/**
 * Devuelve el índice de la última página válida cuando la respuesta llegó vacía
 * por estar fuera de rango (p. ej. se quitó el único elemento de la última página).
 * Devuelve null si la respuesta es utilizable tal cual.
 */
export function fallbackPageIndex<T>(
  result: PageResponse<T>,
  requestedIndex: number,
): number | null {
  if (result.content.length > 0 || requestedIndex <= 0) {
    return null;
  }
  const last = Math.max(0, result.totalPages - 1);
  return last < requestedIndex ? last : null;
}
