import { type APIRequestContext, expect, test } from '@playwright/test';

/** Tareas internas que el E2E puede disparar a mano (el planificador está desactivado con el perfil e2e). */
export type InternalJobName = 'daily-review' | 'pickup-expiration';

/**
 * Secreto de `/api/internal/**`. Se lee del entorno del proceso de Playwright y nunca se imprime.
 * Si falta, la prueba se omite (no tiene sentido fallar: depende del entorno, no del producto).
 */
export function cronSecret(): string {
  const secret = process.env['CRON_SECRET'];
  test.skip(!secret, 'CRON_SECRET no está definido en el entorno del E2E');
  return secret as string;
}

/** Ejecuta una tarea por nombre (`GET /api/internal/jobs/{name}`) y exige 204. Cierra todo lo vencido de la base. */
export async function runJob(request: APIRequestContext, name: InternalJobName): Promise<void> {
  const response = await request.get(`/api/internal/jobs/${name}`, {
    headers: { Authorization: `Bearer ${cronSecret()}` },
  });
  expect(response.status(), `tarea ${name}`).toBe(204);
}

/** Ejecuta el grupo diario (`GET /api/internal/jobs/daily`), el mismo que dispara el cron de Vercel. */
export async function runDailyJobs(request: APIRequestContext): Promise<void> {
  const response = await request.get('/api/internal/jobs/daily', {
    headers: { Authorization: `Bearer ${cronSecret()}` },
  });
  expect(response.status(), 'tareas diarias').toBe(204);
}
