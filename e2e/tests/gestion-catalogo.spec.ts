import { test, expect } from '../support/evidence';
import { DEMO_ACCOUNTS, seedPassword } from '../support/accounts';
import {
  apiLogin,
  bearer,
  createEquipment,
  getEquipment,
  listCategories,
  type ApiEquipment,
} from '../support/api';
import { AppShell } from '../pages/app-shell.page';
import { InventoryPage } from '../pages/inventory.page';
import { LoginPage } from '../pages/login.page';

test.use({ funcionalidad: 'gestion-catalogo' });

// HU-02a (PLAB-13). Cada ejecución crea sus propios equipos con códigos únicos (A-7): no depende de las semillas DEMO-*
// ni borra nada. La API se usa con ADMIN para preparar datos; el navegador entra como ENCARGADO (una sola sesión por cuenta).
const runId = Date.now().toString(36);
const code = (suffix: string): string => `E2E-${runId}-${suffix}`;

interface Problem {
  code: string;
  detail: string;
  errors?: { field: string; message: string }[];
}

let adminToken: string;
let categories: Map<string, number>;

async function loginAs(page: import('@playwright/test').Page, account: (typeof DEMO_ACCOUNTS)[keyof typeof DEMO_ACCOUNTS]) {
  const login = new LoginPage(page);
  await login.goto();
  await login.fill(account.email, seedPassword());
  const response = await login.submitAndWaitForResponse();
  expect(response.status()).toBe(200);
  await expect(page).toHaveURL(/\/catalog$/);
}

test.describe('HU-02a Crear y editar equipos del catálogo', () => {
  test.beforeAll(async ({ request }) => {
    adminToken = await apiLogin(request, DEMO_ACCOUNTS.admin, seedPassword());
    const list = await listCategories(request, adminToken);
    categories = new Map(list.map((c) => [c.name, c.id]));
    expect([...categories.keys()]).toEqual(expect.arrayContaining(['Cómputo', 'Audiovisual', 'Laboratorio']));
  });

  test('CA1 - ENCARGADO crea "Portátil Lenovo" con 5 unidades y aparece en el inventario @smoke', async ({
    page,
    evidence,
  }) => {
    const inventory = new InventoryPage(page);
    const lenovo = code('A1');
    await loginAs(page, DEMO_ACCOUNTS.encargado1);
    await inventory.open();
    await evidence('inventario-del-encargado');

    await inventory.startCreate();
    await expect(inventory.field('categoryId').locator('option')).toHaveText([
      'Selecciona una categoría',
      'Audiovisual',
      'Cómputo',
      'Laboratorio',
    ]);
    await inventory.fillForm({
      inventoryCode: lenovo,
      name: 'Portátil Lenovo',
      category: 'Cómputo',
      totalUnits: 5,
      status: 'Disponible',
    });
    await evidence('formulario-de-alta-completo');

    const response = await inventory.submitAndWaitForResponse('POST');
    expect(response.status()).toBe(201);
    expect(response.headers()['location']).toMatch(/\/api\/equipment\/\d+$/);
    const created = (await response.json()) as ApiEquipment;
    expect(created).toMatchObject({
      inventoryCode: lenovo,
      name: 'Portátil Lenovo',
      categoryName: 'Cómputo',
      totalUnits: 5,
      status: 'DISPONIBLE',
    });

    await expect(inventory.notice).toHaveText('Equipo creado');
    await expect(inventory.form).toHaveCount(0);
    const row = await inventory.findRow(lenovo);
    await expect(row.getByTestId('inventory-name')).toHaveText('Portátil Lenovo');
    await expect(row.getByTestId('inventory-category')).toHaveText('Cómputo');
    await expect(row.getByTestId('inventory-units')).toHaveText('5');
    await expect(row.getByTestId('inventory-status')).toHaveText('Disponible');
    await row.scrollIntoViewIfNeeded();
    await evidence('equipo-creado-con-5-unidades-en-el-inventario');
  });

  test('CA2 - Un código de inventario duplicado se rechaza con "El código de inventario ya existe"', async ({
    page,
    request,
    evidence,
  }) => {
    const inventory = new InventoryPage(page);
    const duplicated = code('A2');
    const existing = await createEquipment(request, adminToken, {
      inventoryCode: duplicated,
      name: 'Proyector original',
      categoryId: categories.get('Audiovisual') as number,
      totalUnits: 2,
    });
    await loginAs(page, DEMO_ACCOUNTS.encargado1);
    await inventory.open();

    await inventory.startCreate();
    await inventory.fillForm({
      inventoryCode: duplicated,
      name: 'Proyector repetido',
      category: 'Audiovisual',
      totalUnits: 1,
    });
    await evidence('alta-con-codigo-existente');

    const response = await inventory.submitAndWaitForResponse('POST');
    expect(response.status()).toBe(409);
    expect(((await response.json()) as Problem).code).toBe('INVENTORY_CODE_EXISTS');
    await expect(inventory.fieldError('inventoryCode')).toHaveText('El código de inventario ya existe');
    await expect(inventory.form).toBeVisible();
    await expect(inventory.notice).toHaveCount(0);
    await evidence('rechazo-codigo-duplicado');

    // El original no se tocó y no se creó un segundo equipo con ese código.
    await inventory.cancel.click();
    await expect(inventory.form).toHaveCount(0);
    const row = await inventory.findRow(duplicated);
    await expect(row).toHaveCount(1);
    await expect(row.getByTestId('inventory-name')).toHaveText('Proyector original');
    expect((await getEquipment(request, adminToken, existing.id)).version).toBe(existing.version);
  });

  test('CA3 - Un equipo con 0 unidades se rechaza con "Las unidades deben ser al menos 1"', async ({
    page,
    request,
    evidence,
  }) => {
    const inventory = new InventoryPage(page);
    const zero = code('A3');
    let posts = 0;
    page.on('request', (r) => {
      if (r.method() === 'POST' && r.url().endsWith('/api/equipment')) posts += 1;
    });
    await loginAs(page, DEMO_ACCOUNTS.encargado1);
    await inventory.open();

    await inventory.startCreate();
    await inventory.fillForm({
      inventoryCode: zero,
      name: 'Multímetro sin unidades',
      category: 'Laboratorio',
      totalUnits: 0,
    });
    await evidence('formulario-con-0-unidades');
    await inventory.submit.click();

    await expect(inventory.fieldError('totalUnits')).toHaveText('Las unidades deben ser al menos 1');
    await expect(inventory.form).toBeVisible();
    expect(posts).toBe(0);
    await evidence('rechazo-unidades-menores-a-1');

    // El backend aplica la misma regla y el mismo mensaje por si alguien salta el formulario.
    const direct = await request.post('/api/equipment', {
      headers: bearer(adminToken),
      data: {
        inventoryCode: zero,
        name: 'Multímetro sin unidades',
        categoryId: categories.get('Laboratorio'),
        totalUnits: 0,
        status: 'DISPONIBLE',
      },
    });
    expect(direct.status()).toBe(400);
    const problem = (await direct.json()) as Problem;
    expect(problem.code).toBe('VALIDATION_ERROR');
    expect(problem.errors).toContainEqual({ field: 'totalUnits', message: 'Las unidades deben ser al menos 1' });
  });

  test('CA4 - Reducir unidades por debajo de lo comprometido muestra "Hay 3 unidades comprometidas" (respuesta simulada, A-5)', async ({
    page,
    request,
    evidence,
  }) => {
    test.info().annotations.push({
      type: 'simulado',
      description:
        'Sin préstamos reales (PLAB-56/57) no hay unidades comprometidas: la respuesta 409 COMMITTED_UNITS se simula en el navegador. ' +
        'El flujo HTTP real con el servicio simulado está en EquipmentCommittedUnitsIT; con préstamos reales irá en PLAB-59.',
    });
    const inventory = new InventoryPage(page);
    const committed = code('A4');
    const equipment = await createEquipment(request, adminToken, {
      inventoryCode: committed,
      name: 'Cámara con préstamo aprobado',
      categoryId: categories.get('Audiovisual') as number,
      totalUnits: 5,
    });
    let sent: Record<string, unknown> | null = null;
    await page.route(`**/api/equipment/${equipment.id}`, async (route) => {
      if (route.request().method() !== 'PUT') return route.continue();
      sent = route.request().postDataJSON() as Record<string, unknown>;
      return route.fulfill({
        status: 409,
        contentType: 'application/problem+json',
        body: JSON.stringify({
          type: 'https://prestalab/errors/committed-units',
          title: 'Unidades comprometidas',
          status: 409,
          detail: 'Hay 3 unidades comprometidas',
          instance: `/api/equipment/${equipment.id}`,
          code: 'COMMITTED_UNITS',
        }),
      });
    });
    await loginAs(page, DEMO_ACCOUNTS.encargado1);
    await inventory.open();
    const row = await inventory.findRow(committed);
    await expect(row.getByTestId('inventory-units')).toHaveText('5');
    await evidence('equipo-de-5-unidades');

    await page.getByTestId(`inventory-edit-${equipment.id}`).click();
    await expect(inventory.formTitle).toHaveText('Editar equipo');
    await expect(inventory.field('totalUnits')).toHaveValue('5');
    await inventory.fillForm({ totalUnits: 2 });
    await evidence('edicion-a-2-unidades');

    const response = await inventory.submitAndWaitForResponse('PUT');
    expect(response.status()).toBe(409);
    expect(sent).toMatchObject({ totalUnits: 2, version: equipment.version, inventoryCode: committed });
    await expect(inventory.fieldError('totalUnits')).toHaveText('Hay 3 unidades comprometidas');
    await expect(inventory.form).toBeVisible();
    await evidence('rechazo-unidades-comprometidas');

    await inventory.cancel.click();
    await expect(row.getByTestId('inventory-units')).toHaveText('5');
    expect((await getEquipment(request, adminToken, equipment.id)).totalUnits).toBe(5);
  });

  test('CA5 - Un equipo DISPONIBLE pasado a MANTENIMIENTO se muestra como "No disponible"', async ({
    page,
    request,
    evidence,
  }) => {
    const inventory = new InventoryPage(page);
    const maintenance = code('A5');
    const equipment = await createEquipment(request, adminToken, {
      inventoryCode: maintenance,
      name: 'Osciloscopio de prueba',
      categoryId: categories.get('Laboratorio') as number,
      totalUnits: 3,
    });
    await loginAs(page, DEMO_ACCOUNTS.encargado1);
    await inventory.open();
    const row = await inventory.findRow(maintenance);
    await expect(row.getByTestId('inventory-status')).toHaveText('Disponible');
    await evidence('equipo-disponible');

    await page.getByTestId(`inventory-edit-${equipment.id}`).click();
    await expect(inventory.field('inventoryCode')).toHaveValue(maintenance);
    await expect(inventory.field('categoryId').locator('option:checked')).toHaveText('Laboratorio');
    await inventory.fillForm({ status: 'No disponible' });
    await evidence('estado-no-disponible-seleccionado');

    const response = await inventory.submitAndWaitForResponse('PUT');
    expect(response.status()).toBe(200);
    expect(((await response.json()) as ApiEquipment).status).toBe('MANTENIMIENTO');
    await expect(inventory.notice).toHaveText('Equipo actualizado');
    await expect(row.getByTestId('inventory-status')).toHaveText('No disponible');
    await expect(row.getByTestId('inventory-units')).toHaveText('3');
    await row.scrollIntoViewIfNeeded();
    await evidence('equipo-mostrado-como-no-disponible');

    const stored = await getEquipment(request, adminToken, equipment.id);
    expect(stored.status).toBe('MANTENIMIENTO');
    expect(stored.version).toBe(equipment.version + 1);
  });

  test('CA6 - ESTUDIANTE no gestiona el catálogo y ve "Acceso denegado"', async ({ page, request, evidence }) => {
    const shell = new AppShell(page);
    const forbidden = code('A6');
    // Primero la API (la sesión del estudiante la reemplaza luego el navegador).
    const studentToken = await apiLogin(request, DEMO_ACCOUNTS.estudiante1, seedPassword());
    const attempt = await request.post('/api/equipment', {
      headers: bearer(studentToken),
      data: {
        inventoryCode: forbidden,
        name: 'Intento de estudiante',
        categoryId: categories.get('Cómputo'),
        totalUnits: 1,
        status: 'DISPONIBLE',
      },
    });
    expect(attempt.status()).toBe(403);
    const problem = (await attempt.json()) as Problem;
    expect(problem.code).toBe('ACCESS_DENIED');
    expect(problem.detail).toBe('Acceso denegado');

    await loginAs(page, DEMO_ACCOUNTS.estudiante1);
    await expect(shell.userRole).toHaveText('ESTUDIANTE');
    await expect(shell.nav('nav-inventory')).toHaveCount(0);
    await evidence('estudiante-sin-menu-de-inventario');

    await page.goto('/inventory');
    await expect(shell.accessDenied).toBeVisible();
    await expect(shell.accessDeniedMessage).toHaveText('Acceso denegado');
    await expect(page.getByTestId('page-inventory')).toHaveCount(0);
    await expect(page.getByTestId('inventory-new')).toHaveCount(0);
    await evidence('estudiante-ve-acceso-denegado');

    // El intento rechazado no creó nada: el inventario no lista ese código.
    const list = await request.get('/api/equipment/inventory?sort=inventoryCode,desc&size=50', {
      headers: bearer(adminToken),
    });
    const names = ((await list.json()) as { content: ApiEquipment[] }).content.map((e) => e.inventoryCode);
    expect(names).not.toContain(forbidden);
  });

  test('Complementaria - Editar con una versión desactualizada recarga el inventario y avisa del conflicto', async ({
    page,
    request,
    evidence,
  }) => {
    const inventory = new InventoryPage(page);
    const stale = code('B1');
    const equipment = await createEquipment(request, adminToken, {
      inventoryCode: stale,
      name: 'Tableta compartida',
      categoryId: categories.get('Cómputo') as number,
      totalUnits: 4,
    });
    await loginAs(page, DEMO_ACCOUNTS.encargado1);
    await inventory.open();
    await inventory.findRow(stale);
    await page.getByTestId(`inventory-edit-${equipment.id}`).click();
    await expect(inventory.field('totalUnits')).toHaveValue('4');

    // Otra persona (ADMIN por la API) edita el mismo equipo mientras el formulario está abierto.
    const other = await request.put(`/api/equipment/${equipment.id}`, {
      headers: bearer(adminToken),
      data: {
        inventoryCode: stale,
        name: 'Tableta compartida',
        categoryId: equipment.categoryId,
        totalUnits: 6,
        status: 'DISPONIBLE',
        version: equipment.version,
      },
    });
    expect(other.status()).toBe(200);
    await inventory.fillForm({ totalUnits: 7 });
    await evidence('formulario-con-version-vieja');

    const response = await inventory.submitAndWaitForResponse('PUT');
    expect(response.status()).toBe(409);
    expect(((await response.json()) as Problem).code).toBe('CONCURRENT_MODIFICATION');
    await expect(inventory.notice).toContainText('Otra operación modificó este registro');
    await expect(inventory.form).toHaveCount(0);
    const row = await inventory.findRow(stale);
    await expect(row.getByTestId('inventory-units')).toHaveText('6');
    await evidence('conflicto-de-version-con-datos-recargados');
  });

  test('Complementaria - La paginación del inventario coincide con la página real de la API', async ({
    page,
    request,
    evidence,
  }) => {
    const inventory = new InventoryPage(page);
    const read = async (index: number) => {
      const response = await request.get(`/api/equipment/inventory?page=${index}&size=20&sort=name,asc`, {
        headers: bearer(adminToken),
      });
      expect(response.status()).toBe(200);
      return (await response.json()) as { content: ApiEquipment[]; page: number; size: number; totalPages: number };
    };
    const first = await read(0);
    await loginAs(page, DEMO_ACCOUNTS.encargado1);
    await inventory.open();
    await expect(inventory.pageInfo).toHaveText(`Página 1 de ${first.totalPages}`);
    await expect(inventory.rows()).toHaveCount(first.content.length);
    await expect(inventory.previous).toBeDisabled();
    await evidence('primera-pagina-del-inventario');

    if (first.totalPages > 1) {
      const second = await read(1);
      await expect(inventory.next).toBeEnabled();
      await inventory.next.click();
      await expect(inventory.pageInfo).toHaveText(`Página 2 de ${first.totalPages}`);
      await expect(inventory.rows().first()).toHaveAttribute('data-testid', `inventory-row-${second.content[0].id}`);
      await expect(inventory.previous).toBeEnabled();
    } else {
      await expect(inventory.next).toBeDisabled();
    }
    await evidence('paginacion-coincide-con-la-api');
  });
});
