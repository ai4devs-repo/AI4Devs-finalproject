import type { APIRequestContext, Page } from '@playwright/test';

/**
 * Fija el reloj del navegador en el mismo instante que `prestalab.clock.fixed-start` del backend (perfil e2e),
 * para que horario de servicio, plazos y tokens JWT coincidan. El tiempo sigue avanzando desde ese instante.
 * Usar antes de `page.goto`. Ejemplo: `await installClock(page, '2026-11-10T09:00:00-05:00')`.
 */
export async function installClock(page: Page, isoInstant: string): Promise<void> {
  await page.clock.install({ time: new Date(isoInstant) });
}

/**
 * Instante actual del BACKEND (perfil e2e: reloj desplazado, A-2), leído del `timestamp` de un ProblemDetail
 * (GET /api/equipment sin sesión responde 401 con la hora de la aplicación, p. ej. "2026-12-28T09:02:54-05:00").
 * Las fechas de las pruebas ("hoy", "mañana") salen de aquí y no del reloj de la máquina, que puede ir por delante.
 */
export async function backendNow(request: APIRequestContext): Promise<string> {
  const response = await request.get('/api/equipment');
  const body = (await response.json()) as { timestamp?: string };
  if (!body.timestamp) {
    throw new Error('El backend no devolvió timestamp: ¿corre con el perfil e2e?');
  }
  return body.timestamp;
}

/** Fecha de hoy según el backend (yyyy-MM-dd, zona de la institución: el timestamp ya trae su desfase). */
export const backendToday = (isoInstant: string): string => isoInstant.slice(0, 10);
