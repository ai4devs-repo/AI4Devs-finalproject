import type { Page } from '@playwright/test';

/**
 * Fija el reloj del navegador en el mismo instante que `prestalab.clock.fixed-start` del backend (perfil e2e),
 * para que horario de servicio, plazos y tokens JWT coincidan. El tiempo sigue avanzando desde ese instante.
 * Usar antes de `page.goto`. Ejemplo: `await installClock(page, '2026-11-10T09:00:00-05:00')`.
 */
export async function installClock(page: Page, isoInstant: string): Promise<void> {
  await page.clock.install({ time: new Date(isoInstant) });
}
