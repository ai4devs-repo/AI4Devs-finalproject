import { HttpContext, HttpContextToken } from '@angular/common/http';

/**
 * Marca una petición de segundo plano (sondeo). Un 401 en ella no dispara la renovación del
 * token ni cierra la sesión, para que el sondeo no alargue la inactividad de la sesión.
 */
export const BACKGROUND_REQUEST = new HttpContextToken<boolean>(() => false);

export function backgroundContext(): HttpContext {
  return new HttpContext().set(BACKGROUND_REQUEST, true);
}
