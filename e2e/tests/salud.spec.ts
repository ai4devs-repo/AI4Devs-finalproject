import { test, expect } from '../support/evidence';
import { HomePage } from '../pages/home.page';

test.use({ funcionalidad: 'infraestructura-salud' });

const apiUrl = process.env.E2E_API_URL ?? 'http://localhost:8080';

test.describe('Infraestructura: prueba de humo de salud @smoke', () => {
  test('CA1 - La API responde UP en /api/actuator/health', async ({ request, page, evidence }) => {
    const response = await request.get(`${apiUrl}/api/actuator/health`);
    expect(response.status()).toBe(200);
    const body = (await response.json()) as { status: string };
    expect(body.status).toBe('UP');
    await page.goto(`${apiUrl}/api/actuator/health`);
    await evidence('api-health-up');
  });

  test('CA2 - La aplicación web carga y muestra el título', async ({ page, evidence }) => {
    const home = new HomePage(page);
    await home.goto();
    await evidence('web-cargada');
    await expect(home.title).toBeVisible();
    await expect(home.title).not.toBeEmpty();
    await evidence('titulo-visible');
  });
});
