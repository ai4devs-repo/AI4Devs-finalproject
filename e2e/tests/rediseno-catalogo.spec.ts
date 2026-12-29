import { type APIRequestContext, type Page } from '@playwright/test';

import { test, expect } from '../support/evidence';
import { DEMO_ACCOUNTS, seedPassword } from '../support/accounts';
import { apiLogin, createEquipment, listCategories, type ApiEquipment } from '../support/api';
import { LoginPage } from '../pages/login.page';
import { SearchPage } from '../pages/search.page';
import {
  VIEWPORTS,
  expectFocusVisible,
  expectNoHorizontalScroll,
  expectTapTargets,
} from '../support/responsive';

test.use({ funcionalidad: 'rediseno-catalogo' });

// HU-UI-05 y HU-UI-10 (unidades). Equipos propios de la ejecución (marca en el nombre), sin tocar las semillas.
const runId = Date.now().toString(36);
const tag = `rdc-${runId}`;

const eq: Record<'U3' | 'U8' | 'U1' | 'MNT', ApiEquipment> = {} as never;
let categoryNames: string[] = [];
let studentCounter = 0;

async function registerStudent(request: APIRequestContext): Promise<{ email: string; password: string }> {
  studentCounter += 1;
  const email = `e2e.${runId}.cat${studentCounter}@institucion.edu`;
  const password = 'Clave2024';
  const response = await request.post('/api/auth/register', {
    data: { fullName: 'Ana Pérez', email, password },
  });
  expect(response.status()).toBe(201);
  return { email, password };
}

async function signIn(page: Page, email: string, password: string): Promise<SearchPage> {
  const login = new LoginPage(page);
  await login.goto();
  await login.fill(email, password);
  const response = await login.submitAndWaitForResponse();
  expect(response.status()).toBe(200);
  await expect(page).toHaveURL(/\/catalog$/);
  const search = new SearchPage(page);
  await expect(search.page).toBeVisible();
  await expect(search.loading).toHaveCount(0);
  return search;
}

/** Abre el panel si está plegado (por debajo de 768 px) y busca por la marca de la ejecución. */
async function searchTag(page: Page, search: SearchPage): Promise<void> {
  const toggle = page.getByTestId('search-filters-toggle');
  if (await toggle.isVisible()) {
    if ((await toggle.getAttribute('aria-expanded')) !== 'true') await toggle.click();
  }
  await search.q.fill(tag);
  await search.searchAndWait();
  await expect(search.loading).toHaveCount(0);
  await expect(search.cards).toHaveCount(4);
}

test.describe('HU-UI-05 y HU-UI-10 Catálogo con búsqueda, filtros e indicador de unidades', () => {
  test.beforeAll(async ({ request }) => {
    const token = await apiLogin(request, DEMO_ACCOUNTS.admin, seedPassword());
    const categories = await listCategories(request, token);
    categoryNames = categories.map((c) => c.name);
    const make = (key: keyof typeof eq, name: string, units: number, status: 'DISPONIBLE' | 'MANTENIMIENTO' = 'DISPONIBLE') =>
      createEquipment(request, token, {
        inventoryCode: `RDC-${runId}-${key}`.toUpperCase(),
        name: `${name} ${tag}`,
        categoryId: categories[0].id,
        totalUnits: units,
        status,
      }).then((created) => {
        eq[key] = created;
      });
    await make('U3', 'Cámara tres', 3);
    await make('U8', 'Proyector ocho', 8);
    await make('U1', 'Trípode uno', 1);
    await make('MNT', 'Micrófono mantenimiento', 2, 'MANTENIMIENTO');
  });

  for (const vp of VIEWPORTS) {
    test(`CA1 - Tabla o tarjetas apiladas y filtros a ${vp.name} px`, async ({ page, request, evidence }) => {
      const account = await registerStudent(request);
      await page.setViewportSize(vp);
      const search = await signIn(page, account.email, account.password);
      const toggle = page.getByTestId('search-filters-toggle');
      const filters = page.locator('#search-filters');

      if (vp.width < 768) {
        await expect(toggle).toBeVisible();
        await expect(toggle).toHaveAttribute('aria-expanded', 'false');
        await expect(toggle).toHaveAttribute('aria-controls', 'search-filters');
        await expect(filters).toBeHidden();
        await expect(search.q).toBeHidden();
        await evidence('panel-plegado');
      } else {
        await expect(toggle).toBeHidden();
        await expect(filters).toBeVisible();
        for (const field of [search.q, search.category, search.from, search.to, search.submit]) {
          await expect(field).toBeVisible();
        }
      }

      await searchTag(page, search);
      await expect(search.results).toHaveJSProperty('tagName', 'TABLE');
      await expect(search.results).toHaveClass(/table-stack/);
      const firstRow = search.cards.first();
      const rowDisplay = await firstRow.evaluate((el) => getComputedStyle(el).display);
      if (vp.width >= 768) {
        await expect(page.locator('thead th')).toHaveText(['Equipo', 'Categoría', 'Disponibilidad', 'Acción']);
        await expect(page.locator('thead th').first()).toBeVisible();
        expect(rowDisplay).toBe('table-row');
      } else {
        expect(rowDisplay).toBe('block');
        const label = await firstRow
          .getByTestId('equipment-category')
          .evaluate((el) => getComputedStyle(el, '::before').content);
        expect(label).toContain('Categoría');
      }
      await expectNoHorizontalScroll(page);
      if (vp.width < 768) {
        await expectTapTargets(page, page.getByTestId('page-search'));
      }
      await evidence(`${vp.name} px con resultados`);
    });
  }

  test('CA2 - Filtros en móvil: el panel se cierra al buscar y el contador muestra 1 filtro', async ({ page, request, evidence }) => {
    const account = await registerStudent(request);
    await page.setViewportSize({ width: 360, height: 800 });
    const search = await signIn(page, account.email, account.password);
    const toggle = page.getByTestId('search-filters-toggle');
    const count = page.getByTestId('search-filters-count');
    await expect(count).toHaveText('Sin filtros');

    await toggle.click();
    await expect(toggle).toHaveAttribute('aria-expanded', 'true');
    await expect(search.q).toBeVisible();
    await search.category.selectOption({ label: categoryNames[0] });
    await expect(count).toHaveText('1 filtro aplicado');
    await evidence('panel-abierto-con-categoria');

    await search.searchAndWait();
    await expect(search.loading).toHaveCount(0);
    await expect(toggle).toHaveAttribute('aria-expanded', 'false');
    await expect(page.locator('#search-filters')).toBeHidden();
    await expect(count).toHaveText('1 filtro aplicado');
    await expect(search.results).toBeVisible();
    await evidence('panel-cerrado-con-contador');

    await toggle.click();
    await search.q.fill('algo');
    await expect(count).toHaveText('2 filtros aplicados');
    await search.from.fill(await search.from.inputValue());
    await expect(count).toHaveText('2 filtros aplicados');
    await evidence('dos-filtros');
  });

  test('CA3 - Rango inválido: mensaje con icono junto al campo, sin búsqueda y con foco en el campo', async ({ page, request, evidence }) => {
    const account = await registerStudent(request);
    await page.setViewportSize({ width: 360, height: 800 });
    const search = await signIn(page, account.email, account.password);
    await page.getByTestId('search-filters-toggle').click();
    const from = await search.from.inputValue();
    let searched = false;
    await page.route('**/api/equipment?**', (route) => {
      searched = true;
      return route.continue();
    });
    const [y, m, d] = from.split('-').map(Number);
    const before = new Date(Date.UTC(y, m - 1, d - 3)).toISOString().slice(0, 10);
    await search.to.fill(before);
    await search.submit.click();
    await expect(search.toError).toHaveText('La fecha fin no puede ser anterior a la fecha inicio');
    await expect(search.toError).toHaveAttribute('role', 'alert');
    await expect(search.toError.locator('svg[aria-hidden="true"]')).toHaveCount(1);
    await expect(search.to).toHaveAttribute('aria-invalid', 'true');
    await expect(search.to).toHaveAttribute('aria-describedby', 'search-to-error');
    await expect(search.to).toBeFocused();
    await expect(page.getByTestId('search-filters-toggle')).toHaveAttribute('aria-expanded', 'true');
    expect(searched).toBe(false);
    await expectNoHorizontalScroll(page);
    await evidence('rango-invalido');
  });

  test('CA4 - Filas: categoría, disponibilidad e indicador de unidades (HU-UI-10)', async ({ page, request, evidence }) => {
    const account = await registerStudent(request);
    await page.setViewportSize({ width: 1024, height: 768 });
    const search = await signIn(page, account.email, account.password);
    await searchTag(page, search);

    const dots = (id: number) => search.card(id).locator('app-units-indicator .dot');
    await expect(search.card(eq.U3.id).getByTestId('equipment-category')).toHaveText(categoryNames[0]);
    await search.expectAvailability(eq.U3.id, 'available', '3 unidades disponibles');
    await expect(dots(eq.U3.id)).toHaveCount(3);
    await search.expectAvailability(eq.U8.id, 'available', '8 unidades disponibles');
    await expect(dots(eq.U8.id)).toHaveCount(5);
    await expect(search.card(eq.U8.id).locator('app-units-indicator .more')).toHaveText('+');
    await search.expectAvailability(eq.U1.id, 'available', '1 unidad disponible');
    await expect(dots(eq.U1.id)).toHaveCount(1);
    await search.expectAvailability(eq.MNT.id, 'unavailable', 'No disponible');
    await expect(dots(eq.MNT.id)).toHaveCount(0);
    await expect(search.card(eq.U3.id).locator('app-units-indicator .dots')).toHaveAttribute('aria-hidden', 'true');
    await expect(search.requestLink(eq.U3.id)).toHaveText('Solicitar');
    await expect(search.requestLink(eq.MNT.id)).toHaveCount(0);
    await evidence('filas-con-indicador');
  });

  test('CA5 - El ENCARGADO ve la disponibilidad sin "Solicitar"', async ({ page, evidence }) => {
    await page.setViewportSize({ width: 1440, height: 900 });
    const search = await signIn(page, DEMO_ACCOUNTS.encargado1.email, seedPassword());
    await searchTag(page, search);
    await search.expectAvailability(eq.U3.id, 'available', '3 unidades disponibles');
    await expect(page.locator('[data-testid^="equipment-request-"]')).toHaveCount(0);
    await expectNoHorizontalScroll(page);
    await evidence('catalogo-del-encargado');
  });

  test('CA6 - Sin resultados y error con reintento usan los estados de pantalla', async ({ page, request, evidence }) => {
    const account = await registerStudent(request);
    await page.setViewportSize({ width: 360, height: 800 });
    const search = await signIn(page, account.email, account.password);
    await page.getByTestId('search-filters-toggle').click();
    await search.q.fill(`sin-coincidencias-${runId}`);
    await search.searchAndWait();
    await expect(search.empty).toHaveText('No se encontraron equipos con esos criterios.');
    await expect(search.empty.locator('svg[aria-hidden="true"]')).toHaveCount(1);
    await expectNoHorizontalScroll(page);
    await evidence('sin-resultados');

    await page.route('**/api/equipment?**', (route) =>
      route.fulfill({
        status: 500,
        contentType: 'application/problem+json',
        body: JSON.stringify({ title: 'Error', status: 500, detail: 'Error del servidor', code: 'INTERNAL' }),
      }),
    );
    await page.getByTestId('search-filters-toggle').click();
    await search.submit.click();
    await expect(search.error).toBeVisible();
    await expect(search.error).toHaveAttribute('role', 'alert');
    await expect(search.retry).toBeVisible();
    await expectTapTargets(page, search.error);
    await evidence('error-con-reintento');
    await page.unroute('**/api/equipment?**');
    await search.retry.click();
    await expect(search.empty).toBeVisible();
  });

  test('CA7 - Paginador y foco por teclado a 360 px', async ({ page, request, evidence }) => {
    const account = await registerStudent(request);
    await page.setViewportSize({ width: 360, height: 800 });
    const search = await signIn(page, account.email, account.password);
    await expect(search.pager).toBeVisible();
    await expect(search.pageInfo).toHaveText(/^\s*Página 1 de \d+\s*$/);
    await expect(search.previous).toHaveText('Anterior');
    await expect(search.next).toHaveText('Siguiente');
    await expectTapTargets(page, search.pager);
    await page.getByTestId('search-filters-toggle').focus();
    await expectFocusVisible(page);
    await evidence('paginador');
  });
});
