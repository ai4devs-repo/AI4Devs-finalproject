import { test, expect } from '../support/evidence';
import { DEMO_ACCOUNTS, seedPassword } from '../support/accounts';
import { apiLogin, bearer, createEquipment, listCategories, type ApiEquipment } from '../support/api';
import { InventoryPage } from '../pages/inventory.page';
import { LoginPage } from '../pages/login.page';
import {
  VIEWPORTS,
  expectFitsViewport,
  expectFocusVisible,
  expectNoHorizontalScroll,
  expectTapTargets,
  gridColumns,
} from '../support/responsive';

test.use({ funcionalidad: 'rediseno-inventario' });

// HU-UI-09 (lote 4B). Datos propios de la ejecución, con códigos únicos; no se borra nada (A-7).
const runId = Date.now().toString(36);
const code = (suffix: string): string => `E2E-${runId}-${suffix}`;
const LONG_NAME = 'Osciloscopio digital de cuatro canales con generador de funciones integrado';

let adminToken: string;
let categoryId: number;
let seeded: ApiEquipment[] = [];

/** Como `InventoryPage.findRow`, pero espera a que el paginador cambie de página antes de seguir (sin saltarse ninguna). */
async function findRow(inventory: InventoryPage, inventoryCode: string): Promise<import('@playwright/test').Locator> {
  await expect(inventory.table).toBeVisible();
  for (;;) {
    const row = inventory
      .rows()
      .filter({ has: inventory.table.page().getByTestId('inventory-code').getByText(inventoryCode, { exact: true }) });
    if ((await row.count()) > 0) return row;
    if (await inventory.next.isDisabled()) {
      throw new Error(`El equipo ${inventoryCode} no aparece en ninguna página del inventario`);
    }
    const before = (await inventory.pageInfo.textContent()) ?? '';
    await inventory.next.click();
    await expect(inventory.pageInfo).not.toHaveText(before);
    await expect(inventory.table).toBeVisible();
  }
}

async function signInStaff(page: import('@playwright/test').Page): Promise<InventoryPage> {
  const login = new LoginPage(page);
  await login.goto();
  await login.fill(DEMO_ACCOUNTS.encargado1.email, seedPassword());
  const response = await login.submitAndWaitForResponse();
  expect(response.status()).toBe(200);
  await expect(page).toHaveURL(/\/catalog$/);
  const inventory = new InventoryPage(page);
  if (page.viewportSize() && page.viewportSize()!.width < 768) {
    await page.getByTestId('menu-toggle').click();
  }
  await inventory.open();
  return inventory;
}

test.describe('HU-UI-09 Inventario y formulario de equipo', () => {
  test.beforeAll(async ({ request }) => {
    adminToken = await apiLogin(request, DEMO_ACCOUNTS.admin, seedPassword());
    const categories = await listCategories(request, adminToken);
    categoryId = categories.find((c) => c.name === 'Cómputo')!.id;
    // 22 equipos: garantizan una página completa de 20 filas y una segunda página.
    for (let i = 0; i < 22; i++) {
      seeded.push(
        await createEquipment(request, adminToken, {
          inventoryCode: code(`R${String(i).padStart(2, '0')}`),
          name: i === 0 ? LONG_NAME : `Equipo de pruebas ${runId} ${i}`,
          categoryId,
          totalUnits: 3 + i,
          status: i % 5 === 0 ? 'MANTENIMIENTO' : 'DISPONIBLE',
        }),
      );
    }
  });

  for (const vp of VIEWPORTS) {
    test(`CA1 - Inventario sin desplazamiento horizontal y en su forma correcta a ${vp.name} px`, async ({
      page,
      evidence,
    }) => {
      await page.setViewportSize(vp);
      const inventory = await signInStaff(page);
      await expect(inventory.rows()).toHaveCount(20);
      await expect(page.locator('h1')).toHaveText('Inventario');
      await expectNoHorizontalScroll(page);
      await expectFitsViewport(page, inventory.table);
      await expect(inventory.pageInfo).toHaveText(/^\s*Página 1 de \d+\s*$/);

      const firstRow = inventory.rows().first();
      if (vp.width >= 768) {
        await expect(page.locator('thead th')).toHaveCount(6);
        await expect(page.locator('thead th').first()).toBeVisible();
        const rowDisplay = await firstRow.evaluate((el) => getComputedStyle(el).display);
        expect(rowDisplay).toBe('table-row');
        const align = await firstRow.getByTestId('inventory-units').evaluate((el) => getComputedStyle(el).textAlign);
        expect(['right', 'end']).toContain(align);
        const sticky = await page.locator('thead th').first().evaluate((el) => getComputedStyle(el).position);
        expect(sticky).toBe('sticky');
      } else {
        const rowDisplay = await firstRow.evaluate((el) => getComputedStyle(el).display);
        expect(rowDisplay).toBe('block');
        const label = await firstRow
          .getByTestId('inventory-units')
          .evaluate((el) => getComputedStyle(el, '::before').content);
        expect(label).toContain('Unidades');
        await expectTapTargets(page, page.getByTestId('page-inventory'));
        await expectFocusVisible(page);
      }
      await expect(firstRow.getByTestId('inventory-status').locator('svg')).toBeVisible();
      await evidence(`inventario a ${vp.name} px`);
    });
  }

  test('CA2 - Etiquetas de estado con icono y texto exactos', async ({ page, evidence }) => {
    await page.setViewportSize({ width: 1440, height: 900 });
    const inventory = await signInStaff(page);
    const row = await findRow(inventory, code('R00'));
    await expect(row.getByTestId('inventory-status')).toHaveText('No disponible');
    await expect(row.getByTestId('inventory-name')).toHaveText(LONG_NAME);
    while (await inventory.previous.isEnabled()) {
      await Promise.all([
        page.waitForResponse((r) => r.url().includes('/api/equipment/inventory')),
        inventory.previous.click(),
      ]);
      await expect(inventory.table).toBeVisible();
    }
    const row1 = await findRow(inventory, code('R01'));
    await expect(row1.getByTestId('inventory-status')).toHaveText('Disponible');
    await evidence('estados');
  });

  for (const vp of VIEWPORTS) {
    test(`CA3 - Formulario en ${vp.width >= 768 ? 'dos columnas' : 'una columna'} y error accesible a ${vp.name} px`, async ({
      page,
      evidence,
    }) => {
      await page.setViewportSize(vp);
      const inventory = await signInStaff(page);
      await inventory.startCreate();
      const grid = page.locator('[data-testid="equipment-form"] .form-grid');
      expect(await gridColumns(grid)).toBe(vp.width >= 768 ? 2 : 1);
      await expectNoHorizontalScroll(page);
      await expectFitsViewport(page, inventory.form);
      if (vp.width < 768) await expectTapTargets(page, inventory.form);

      await inventory.field('totalUnits').fill('');
      await inventory.submit.click();
      await expect(inventory.fieldError('inventoryCode')).toHaveText('Ingresa el código de inventario');
      await expect(inventory.fieldError('inventoryCode')).toHaveAttribute('role', 'alert');
      await expect(inventory.field('inventoryCode')).toHaveAttribute('aria-invalid', 'true');
      await expect(inventory.field('inventoryCode')).toHaveAttribute(
        'aria-describedby',
        'equipment-inventoryCode-error',
      );
      await expect(inventory.field('inventoryCode')).toBeFocused();
      await expect(inventory.fieldError('inventoryCode').locator('svg')).toBeVisible();
      await expectNoHorizontalScroll(page);
      await evidence(`formulario con errores a ${vp.name} px`);
    });
  }

  test('CA4 - Conflicto de edición: cierra el formulario, avisa con icono y recarga la tabla', async ({
    page,
    request,
    evidence,
  }) => {
    await page.setViewportSize({ width: 360, height: 800 });
    const inventory = await signInStaff(page);
    const target = seeded[1];
    const row = await findRow(inventory, target.inventoryCode);
    await row.getByTestId(`inventory-edit-${target.id}`).click();
    await expect(inventory.form).toBeVisible();
    await inventory.field('name').fill('Cambio local en conflicto');

    const update = await request.put(`/api/equipment/${target.id}`, {
      headers: bearer(adminToken),
      data: {
        inventoryCode: target.inventoryCode,
        name: target.name,
        description: null,
        categoryId,
        totalUnits: 99,
        status: 'DISPONIBLE',
        version: target.version,
      },
    });
    expect(update.status(), await update.text()).toBe(200);

    const [response] = await Promise.all([
      page.waitForResponse((r) => r.url().endsWith(`/api/equipment/${target.id}`) && r.request().method() === 'PUT'),
      inventory.submit.click(),
    ]);
    expect(response.status()).toBe(409);
    await expect(inventory.form).toHaveCount(0);
    await expect(inventory.notice).toHaveText(
      'Otra operación modificó este registro. Actualiza e intenta de nuevo',
    );
    await expect(inventory.notice.locator('svg')).toBeVisible();
    await expectNoHorizontalScroll(page);
    const refreshed = await findRow(inventory, target.inventoryCode);
    await expect(refreshed.getByTestId('inventory-units')).toHaveText('99');
    await expect(refreshed.getByTestId('inventory-name')).toHaveText(target.name);
    await evidence('conflicto-de-edicion');
  });

  test('CA5 - Paginador conserva ids y textos', async ({ page, evidence }) => {
    await page.setViewportSize({ width: 360, height: 800 });
    const inventory = await signInStaff(page);
    await expect(inventory.previous).toBeDisabled();
    await expect(inventory.previous).toHaveText('Anterior');
    await expect(inventory.next).toHaveText('Siguiente');
    await expect(inventory.pageInfo).toHaveText(/^\s*Página 1 de \d+\s*$/);
    await inventory.next.click();
    await expect(inventory.pageInfo).toHaveText(/^\s*Página 2 de \d+\s*$/);
    await expectNoHorizontalScroll(page);
    await evidence('pagina-2');
  });
});
