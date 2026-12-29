import { type APIRequestContext, type Page } from '@playwright/test';

import { test, expect } from '../support/evidence';
import { DEMO_ACCOUNTS, seedPassword, type DemoAccount } from '../support/accounts';
import { apiLogin, bearer, createEquipment, listCategories, type ApiEquipment } from '../support/api';
import { backendNow, backendToday, installClock } from '../support/clock';
import { SQL_SKIP_REASON, insertLoan, plusDays, retireEquipment, setTotalUnits, sqlAvailable } from '../support/sql';
import { LoginPage } from '../pages/login.page';
import { SearchPage } from '../pages/search.page';

test.use({ funcionalidad: 'consultar-disponibilidad' });

// HU-03 (PLAB-14, PLAB-59). Cada ejecución crea sus propios equipos E2E-<marca>-... por la API como ADMIN (A-7): no
// depende de las semillas DEMO-* ni borra nada. Los préstamos APROBADO/ENTREGADO/... se insertan por SQL en el stack
// desechable porque POST /api/loans no existe aún (PLAB-60); sin SQL esos criterios se omiten con motivo explícito.
// "Hoy" sale del reloj del BACKEND (perfil e2e, A-2) y el navegador se alinea con el mismo instante.
const runId = Date.now().toString(36);
const tag = `e2e-${runId}`; // en minúsculas: se usa también como texto de búsqueda
const code = (suffix: string): string => `E2E-${runId}-${suffix}`.toUpperCase();

interface Problem {
  code: string;
  errors?: { field: string; message: string }[];
}

interface AvailabilityItem {
  id: number;
  inventoryCode: string;
  name: string;
  categoryName: string;
  status: string;
  availableUnits: number;
  totalUnits: number;
}

interface AvailabilityPage {
  content: AvailabilityItem[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
}

let adminToken: string;
let categories: Map<string, number>;
let today: string;

// Equipos propios de la ejecución. Los que dependen de SQL se preparan solo si hay SQL.
const eq: Record<string, ApiEquipment> = {};
const day = (offset: number): string => plusDays(today, offset);

async function newEquipment(
  request: APIRequestContext,
  key: string,
  name: string,
  units: number,
  category = 'Audiovisual',
  status: 'DISPONIBLE' | 'MANTENIMIENTO' = 'DISPONIBLE',
): Promise<ApiEquipment> {
  const created = await createEquipment(request, adminToken, {
    inventoryCode: code(key),
    name,
    categoryId: categories.get(category) as number,
    totalUnits: units,
    status,
  });
  eq[key] = created;
  return created;
}

/** Entra como `account` con el reloj del navegador alineado con el del backend (menos `daysBehind` días). */
async function loginAs(
  page: Page,
  request: APIRequestContext,
  account: DemoAccount,
  daysBehind = 0,
): Promise<SearchPage> {
  const now = new Date(await backendNow(request));
  await installClock(page, new Date(now.getTime() - daysBehind * 86_400_000).toISOString());
  const login = new LoginPage(page);
  await login.goto();
  await login.fill(account.email, seedPassword());
  const response = await login.submitAndWaitForResponse();
  expect(response.status()).toBe(200);
  await expect(page).toHaveURL(/\/catalog$/);
  const search = new SearchPage(page);
  await expect(search.page).toBeVisible();
  await expect(search.loading).toHaveCount(0);
  return search;
}

async function json<T>(response: { json(): Promise<unknown> }): Promise<T> {
  return (await response.json()) as T;
}

test.describe('HU-03 Consulta de disponibilidad', () => {
  test.beforeAll(async ({ request }) => {
    adminToken = await apiLogin(request, DEMO_ACCOUNTS.admin, seedPassword());
    categories = new Map((await listCategories(request, adminToken)).map((c) => [c.name, c.id]));
    today = backendToday(await backendNow(request));

    // CA1..CA9: un equipo por escenario, con el nombre del escenario y la marca de la ejecución.
    await newEquipment(request, 'CA1', `Cámara ${tag} Canon EOS R10`, 3);
    await newEquipment(request, 'CA2', `Proyector ${tag} Epson`, 3);
    await newEquipment(request, 'CA3', `Trípode ${tag} Manfrotto`, 5);
    await newEquipment(request, 'CA4', `Microscopio ${tag} Olympus`, 5, 'Laboratorio');
    await newEquipment(request, 'CA4B', `Multímetro ${tag} Fluke`, 2, 'Laboratorio');
    await newEquipment(request, 'CA4C', `Laptop ${tag} Lenovo`, 1, 'Cómputo');
    await newEquipment(request, 'CA5A', `Micrófono ${tag}-cat Shure`, 2);
    await newEquipment(request, 'CA5B', `Parlante ${tag}-cat JBL`, 2);
    await newEquipment(request, 'CA5C', `Servidor ${tag}-cat Dell`, 2, 'Cómputo');
    await newEquipment(request, 'CA6M', `Mantenimiento ${tag}-sc6 Equipo`, 4, 'Cómputo', 'MANTENIMIENTO');
    await newEquipment(request, 'CA6R', `Retirado ${tag}-sc6 Equipo`, 4, 'Cómputo');
    // Solicitar (complementario): uno con unidades y uno en mantenimiento, ambos sin SQL.
    await newEquipment(request, 'RQA', `Solicitable ${tag}-rq Equipo`, 2);
    await newEquipment(request, 'RQM', `Mantenimiento ${tag}-rq Equipo`, 2, 'Cómputo', 'MANTENIMIENTO');
    // Paginación: 13 equipos con el mismo texto (12 por página).
    for (let i = 1; i <= 13; i++) {
      await newEquipment(request, `PG${i}`, `Paginación ${tag}-pg ${String(i).padStart(2, '0')}`, 1, 'Cómputo');
    }

    if (sqlAvailable()) {
      insertLoan({ equipmentId: eq.CA1.id, quantity: 1, status: 'APROBADO', start: day(1), end: day(3) });
      insertLoan({ equipmentId: eq.CA2.id, quantity: 1, status: 'APROBADO', start: day(1), end: day(3) });
      insertLoan({ equipmentId: eq.CA3.id, quantity: 2, status: 'SOLICITADO', start: day(1), end: day(3) });
      // Entregado hace 5 días, fecha fin hace 2 días, sin devolver.
      insertLoan({ equipmentId: eq.CA4.id, quantity: 2, status: 'ENTREGADO', start: day(-5), end: day(-2) });
      // El total bajó a 1 (devolución con pérdidas) mientras 2 unidades siguen retenidas por un APROBADO.
      insertLoan({ equipmentId: eq.CA4B.id, quantity: 2, status: 'APROBADO', start: day(1), end: day(2) });
      setTotalUnits(eq.CA4B.id, 1);
      // Un día, aprobado a las 5:00 PM del día de inicio: plazo hasta las 10:00 AM del día siguiente.
      insertLoan({
        equipmentId: eq.CA4C.id,
        quantity: 1,
        status: 'APROBADO',
        start: day(1),
        end: day(1),
        approvedAt: `${day(1)} 17:00:00`,
        pickupDeadline: `${day(2)} 10:00:00`,
      });
      retireEquipment(eq.CA6R.id);
    }
  });

  test('CA1 - Buscar "cámara" en un rango muestra 2 de 3 unidades con un APROBADO que se cruza', async ({
    page,
    request,
    evidence,
  }) => {
    test.skip(!sqlAvailable(), SQL_SKIP_REASON);
    const search = await loginAs(page, request, DEMO_ACCOUNTS.estudiante1);
    await evidence('catalogo-del-estudiante');

    // Préstamo APROBADO de 1 unidad de T+1 a T+3; rango consultado de T+2 a T+4 (el "10 al 12" y el "11 al 13").
    const response = await search.search({ q: `CÁMARA ${tag}`, from: day(2), to: day(4) });
    await evidence('busqueda-con-texto-y-rango');

    expect(response.status()).toBe(200);
    const url = new URL(response.url());
    expect(url.searchParams.get('from')).toBe(day(2));
    expect(url.searchParams.get('to')).toBe(day(4));
    const body = await json<AvailabilityPage>(response);
    expect(body.totalElements).toBe(1);
    expect(body.content[0]).toMatchObject({ id: eq.CA1.id, name: eq.CA1.name, availableUnits: 2 });
    // Contrato 0.9.0 (PLAB-22): cada resultado expone totalUnits, un entero coherente con las unidades del equipo.
    expect(body.content[0]).toHaveProperty('totalUnits');
    expect(Number.isInteger(body.content[0].totalUnits)).toBe(true);
    expect(body.content[0].totalUnits).toBe(eq.CA1.totalUnits);
    expect(body.content[0].totalUnits).toBeGreaterThanOrEqual(body.content[0].availableUnits);
    await expect(search.cards).toHaveCount(1);
    await expect(search.card(eq.CA1.id).getByTestId('equipment-name')).toHaveText(eq.CA1.name);
    await expect(search.card(eq.CA1.id).getByTestId('equipment-category')).toHaveText('Audiovisual');
    await search.expectAvailability(eq.CA1.id, 'available', '2 unidades disponibles');
    await evidence('camara-con-2-unidades-disponibles');
  });

  test('CA2 - El día en que termina un préstamo todavía retiene su unidad y al día siguiente ya no', async ({
    page,
    request,
    evidence,
  }) => {
    test.skip(!sqlAvailable(), SQL_SKIP_REASON);
    const search = await loginAs(page, request, DEMO_ACCOUNTS.estudiante1);

    // El APROBADO termina en T+3: un rango que empieza ese mismo día ve 2 de 3.
    await search.search({ q: eq.CA2.name, from: day(3), to: day(5) });
    await search.expectAvailability(eq.CA2.id, 'available', '2 unidades disponibles');
    await evidence('rango-que-empieza-el-dia-que-termina-el-prestamo');

    // Un rango que empieza al día siguiente ya ve las 3 unidades.
    await search.search({ q: eq.CA2.name, from: day(4), to: day(5) });
    await search.expectAvailability(eq.CA2.id, 'available', '3 unidades disponibles');
    await evidence('rango-que-empieza-el-dia-siguiente-ve-las-3-unidades');
  });

  test('CA3 - Una solicitud SOLICITADO en el mismo rango no retiene unidades', async ({ page, request, evidence }) => {
    test.skip(!sqlAvailable(), SQL_SKIP_REASON);
    const search = await loginAs(page, request, DEMO_ACCOUNTS.estudiante1);

    await search.search({ q: eq.CA3.name, from: day(1), to: day(3) });

    await search.expectAvailability(eq.CA3.id, 'available', '5 unidades disponibles');
    await evidence('solicitud-pendiente-no-retiene-5-de-5');
  });

  test('CA4 - Un préstamo ENTREGADO con fecha fin pasada sin devolver sigue reteniendo unidades', async ({
    page,
    request,
    evidence,
  }) => {
    test.skip(!sqlAvailable(), SQL_SKIP_REASON);
    const search = await loginAs(page, request, DEMO_ACCOUNTS.estudiante1);

    // ENTREGADO de 2 unidades, fin hace 2 días, sin devolver: descuenta en un rango futuro y también en el de hoy.
    await search.search({ q: eq.CA4.name, from: day(1), to: day(3) });
    await search.expectAvailability(eq.CA4.id, 'available', '3 unidades disponibles');
    await evidence('rango-futuro-con-entregado-vencido-3-de-5');

    await search.search({ q: eq.CA4.name, from: day(0), to: day(0) });
    await search.expectAvailability(eq.CA4.id, 'available', '3 unidades disponibles');
    await evidence('rango-de-hoy-con-entregado-vencido-3-de-5');
  });

  test('CA4b - La disponibilidad nunca se muestra negativa: 2 unidades retenidas de un total de 1 dan 0', async ({
    page,
    request,
    evidence,
  }) => {
    test.skip(!sqlAvailable(), SQL_SKIP_REASON);
    const search = await loginAs(page, request, DEMO_ACCOUNTS.estudiante1);

    const response = await search.search({ q: eq.CA4B.name, from: day(1), to: day(2) });

    const body = await json<AvailabilityPage>(response);
    expect(body.content[0]).toMatchObject({ id: eq.CA4B.id, availableUnits: 0 });
    await search.expectAvailability(eq.CA4B.id, 'soldout', 'Agotado en estas fechas');
    await expect(search.requestLink(eq.CA4B.id)).toHaveCount(0);
    await evidence('agotado-sin-numeros-negativos');
  });

  test('CA4c - Un APROBADO de un día aprobado a las 5:00 PM retiene su unidad al día siguiente', async ({
    page,
    request,
    evidence,
  }) => {
    test.skip(!sqlAvailable(), SQL_SKIP_REASON);
    const search = await loginAs(page, request, DEMO_ACCOUNTS.estudiante1);

    // Préstamo de T+1 a T+1, plazo hasta las 10:00 AM de T+2: el rango T+2 a T+2 ya lo ve agotado.
    await search.search({ q: eq.CA4C.name, from: day(2), to: day(2) });
    await search.expectAvailability(eq.CA4C.id, 'soldout', 'Agotado en estas fechas');
    await expect(search.requestLink(eq.CA4C.id)).toHaveCount(0);
    await evidence('dia-siguiente-agotado-por-el-plazo-de-recogida');

    // Un día después del plazo la unidad vuelve a estar libre.
    await search.search({ q: eq.CA4C.name, from: day(3), to: day(3) });
    await search.expectAvailability(eq.CA4C.id, 'available', '1 unidad disponible');
    await evidence('dos-dias-despues-la-unidad-esta-libre');
  });

  test('CA5 - Filtrar por la categoría "Audiovisual" muestra solo sus 2 equipos @smoke', async ({
    page,
    request,
    evidence,
  }) => {
    const search = await loginAs(page, request, DEMO_ACCOUNTS.estudiante1);
    await expect(search.category.locator('option')).toHaveText([
      'Todas las categorías',
      'Audiovisual',
      'Cómputo',
      'Laboratorio',
    ]);

    // Sin filtro de categoría aparecen los 3 equipos de la ejecución (2 Audiovisual y 1 Cómputo).
    await search.search({ q: `${tag}-cat`, from: day(1), to: day(2) });
    await expect(search.cards).toHaveCount(3);
    await evidence('sin-filtro-de-categoria-3-equipos');

    const response = await search.search({ q: `${tag}-cat`, category: 'Audiovisual', from: day(1), to: day(2) });

    expect(new URL(response.url()).searchParams.get('categoryId')).toBe(String(categories.get('Audiovisual')));
    await expect(search.cards).toHaveCount(2);
    await expect(search.card(eq.CA5A.id)).toBeVisible();
    await expect(search.card(eq.CA5B.id)).toBeVisible();
    await expect(search.card(eq.CA5C.id)).toHaveCount(0);
    await expect(search.page.getByTestId('equipment-category')).toHaveText(['Audiovisual', 'Audiovisual']);
    await evidence('solo-los-2-equipos-de-audiovisual');
  });

  test('CA6 - Un equipo en MANTENIMIENTO se ve "No disponible" y el dado de baja no aparece', async ({
    page,
    request,
    evidence,
  }) => {
    test.skip(!sqlAvailable(), SQL_SKIP_REASON); // la baja (HU-02b) aún no tiene endpoint: se marca deleted_at por SQL
    const search = await loginAs(page, request, DEMO_ACCOUNTS.estudiante1);

    const response = await search.search({ q: `${tag}-sc6`, from: day(1), to: day(2) });

    const body = await json<AvailabilityPage>(response);
    expect(body.totalElements).toBe(1);
    expect(body.content[0]).toMatchObject({ id: eq.CA6M.id, status: 'MANTENIMIENTO', availableUnits: 0 });
    await expect(search.cards).toHaveCount(1);
    await search.expectAvailability(eq.CA6M.id, 'unavailable', 'No disponible');
    await expect(search.requestLink(eq.CA6M.id)).toHaveCount(0);
    await expect(search.card(eq.CA6R.id)).toHaveCount(0);
    await expect(search.page).not.toContainText('Retirado');
    await evidence('mantenimiento-no-disponible-y-retirado-ausente');
  });

  test('CA7 - Un rango de 8 días muestra "El rango máximo es de 7 días" y no ejecuta la búsqueda', async ({
    page,
    request,
    evidence,
  }) => {
    const search = await loginAs(page, request, DEMO_ACCOUNTS.estudiante1);
    const calls: string[] = [];
    page.on('request', (r) => {
      if (new URL(r.url()).pathname === '/api/equipment') calls.push(r.url());
    });

    // Del día T al T+7 son 8 días contando ambos extremos.
    await search.setRange(day(0), day(7));
    await evidence('rango-de-8-dias-ingresado');
    await search.submit.click();

    await expect(search.toError).toHaveText('El rango máximo es de 7 días');
    await expect(search.fromError).toHaveCount(0);
    expect(calls).toHaveLength(0);
    await evidence('mensaje-de-rango-maximo-sin-busqueda');

    // El límite exacto (7 días) sí se busca.
    await search.setRange(day(0), day(6));
    const response = await search.searchAndWait();
    expect(response.status()).toBe(200);
    await expect(search.toError).toHaveCount(0);
    await evidence('rango-de-7-dias-si-se-busca');
  });

  test('CA8 - Un rango invertido muestra "La fecha fin no puede ser anterior a la fecha inicio"', async ({
    page,
    request,
    evidence,
  }) => {
    const search = await loginAs(page, request, DEMO_ACCOUNTS.estudiante1);
    const calls: string[] = [];
    page.on('request', (r) => {
      if (new URL(r.url()).pathname === '/api/equipment') calls.push(r.url());
    });

    await search.setRange(day(2), day(0));
    await search.submit.click();

    await expect(search.toError).toHaveText('La fecha fin no puede ser anterior a la fecha inicio');
    expect(calls).toHaveLength(0);
    await evidence('mensaje-de-rango-invertido');
  });

  test('CA9 - Una fecha de inicio anterior a hoy muestra "La fecha de inicio no puede ser anterior a hoy"', async ({
    page,
    request,
    evidence,
  }) => {
    const search = await loginAs(page, request, DEMO_ACCOUNTS.estudiante1);
    const calls: string[] = [];
    page.on('request', (r) => {
      if (new URL(r.url()).pathname === '/api/equipment') calls.push(r.url());
    });

    await search.setRange(day(-1), day(1));
    await search.submit.click();

    await expect(search.fromError).toHaveText('La fecha de inicio no puede ser anterior a hoy');
    await expect(search.toError).toHaveCount(0);
    expect(calls).toHaveLength(0);
    await evidence('mensaje-de-fecha-pasada');
  });

  // ------------------------------------------------------------------------------------------------------------
  // Pruebas complementarias: lo que el frontend escribió contra el diseño y debe coincidir con el backend real.

  test('Servidor - los errores 400 por campo de la API se muestran bajo el campo correcto', async ({
    page,
    request,
    evidence,
  }) => {
    // El navegador cree que hoy es ayer: acepta el rango y es el backend quien rechaza "inicio anterior a hoy".
    const search = await loginAs(page, request, DEMO_ACCOUNTS.estudiante1, 1);
    await expect(search.fromError).toHaveText('La fecha de inicio no puede ser anterior a hoy');
    await expect(search.toError).toHaveCount(0);
    await expect(search.results).toHaveCount(0);
    await evidence('error-del-servidor-bajo-fecha-de-inicio');

    // Al corregir el rango el error del servidor se limpia y la búsqueda funciona.
    await search.setRange(day(0), day(0));
    const response = await search.searchAndWait();
    expect(response.status()).toBe(200);
    await expect(search.fromError).toHaveCount(0);
    await expect(search.results).toBeVisible();
    await evidence('rango-corregido-sin-error');
  });

  test('API - GET /api/equipment valida el rango y devuelve el error en el campo que indica el contrato', async ({
    request,
  }) => {
    const get = (from: string, to: string, extra = ''): ReturnType<APIRequestContext['get']> =>
      request.get(`/api/equipment?from=${from}&to=${to}${extra}`, { headers: bearer(adminToken) });
    const expectError = async (
      response: Awaited<ReturnType<typeof get>>,
      field: string,
      message: string,
    ): Promise<void> => {
      expect(response.status()).toBe(400);
      const problem = await json<Problem>(response);
      expect(problem.code).toBe('VALIDATION_ERROR');
      expect(problem.errors).toEqual([{ field, message }]);
    };

    await expectError(await get(day(0), day(7)), 'to', 'El rango máximo es de 7 días');
    await expectError(await get(day(2), day(0)), 'to', 'La fecha fin no puede ser anterior a la fecha inicio');
    await expectError(await get(day(-1), day(1)), 'from', 'La fecha de inicio no puede ser anterior a hoy');
    expect((await get(day(0), day(6))).status()).toBe(200);
    expect((await get(day(0), day(0), '&size=51')).status()).toBe(200);
    const capped = await json<AvailabilityPage>(await get(day(0), day(0), '&size=51'));
    expect(capped.size).toBeLessThanOrEqual(50);
    const anonymous = await request.get(`/api/equipment?from=${day(0)}&to=${day(0)}`);
    expect(anonymous.status()).toBe(401);
  });

  test('Complementaria - Solicitar solo aparece para ESTUDIANTE con unidades y lleva equipo y rango', async ({
    page,
    request,
    evidence,
  }) => {
    const search = await loginAs(page, request, DEMO_ACCOUNTS.estudiante1);

    await search.search({ q: `${tag}-rq`, from: day(1), to: day(3) });
    await expect(search.cards).toHaveCount(2);
    await search.expectAvailability(eq.RQA.id, 'available', '2 unidades disponibles');
    await search.expectAvailability(eq.RQM.id, 'unavailable', 'No disponible');
    await expect(search.requestLink(eq.RQA.id)).toBeVisible();
    await expect(search.requestLink(eq.RQM.id)).toHaveCount(0);
    await evidence('solicitar-solo-en-el-equipo-con-unidades');

    await search.requestLink(eq.RQA.id).click();

    await expect(page).toHaveURL(
      new RegExp(`/loans/new\\?equipmentId=${eq.RQA.id}&from=${day(1)}&to=${day(3)}$`),
    );
    await expect(page.getByTestId('page-loan-request')).toBeVisible();
    await evidence('navegacion-a-solicitar-con-equipo-y-rango');
  });

  test('Complementaria - ENCARGADO consulta la disponibilidad pero no ve Solicitar', async ({
    page,
    request,
    evidence,
  }) => {
    const search = await loginAs(page, request, DEMO_ACCOUNTS.encargado1);

    await search.search({ q: `${tag}-rq`, from: day(1), to: day(3) });

    await search.expectAvailability(eq.RQA.id, 'available', '2 unidades disponibles');
    await expect(search.card(eq.RQA.id)).toBeVisible();
    await expect(search.requestLink(eq.RQA.id)).toHaveCount(0);
    await expect(page.locator('[data-testid^="equipment-request-"]')).toHaveCount(0);
    await evidence('encargado-ve-disponibilidad-sin-boton-solicitar');
  });

  test('Complementaria - Sin coincidencias se muestra el estado vacío', async ({ page, request, evidence }) => {
    const search = await loginAs(page, request, DEMO_ACCOUNTS.estudiante1);

    await search.search({ q: `${tag}-no-existe`, from: day(1), to: day(2) });

    await expect(search.empty).toHaveText('No se encontraron equipos con esos criterios.');
    await expect(search.results).toHaveCount(0);
    await evidence('sin-coincidencias');
  });

  test('Complementaria - La paginación pide 12 por página y navega entre páginas', async ({
    page,
    request,
    evidence,
  }) => {
    const search = await loginAs(page, request, DEMO_ACCOUNTS.estudiante1);

    const first = await search.search({ q: `${tag}-pg`, from: day(1), to: day(2) });
    const params = new URL(first.url()).searchParams;
    expect(params.get('page')).toBe('0');
    expect(params.get('size')).toBe('12');
    const body = await json<AvailabilityPage>(first);
    expect(body).toMatchObject({ page: 0, size: 12, totalElements: 13, totalPages: 2 });
    await expect(search.cards).toHaveCount(12);
    await expect(search.pageInfo).toHaveText('Página 1 de 2');
    await expect(search.previous).toBeDisabled();
    await expect(search.next).toBeEnabled();
    await evidence('pagina-1-de-2-con-12-equipos');

    const [second] = await Promise.all([
      page.waitForResponse((r) => new URL(r.url()).pathname === '/api/equipment' && r.url().includes('page=1')),
      search.next.click(),
    ]);
    expect(new URL(second.url()).searchParams.get('q')).toBe(`${tag}-pg`);
    await expect(search.pageInfo).toHaveText('Página 2 de 2');
    await expect(search.cards).toHaveCount(1);
    await expect(search.card(eq.PG13.id)).toBeVisible();
    await expect(search.next).toBeDisabled();
    await evidence('pagina-2-de-2-con-1-equipo');

    await search.previous.click();
    await expect(search.pageInfo).toHaveText('Página 1 de 2');
    await expect(search.cards).toHaveCount(12);
    await evidence('de-vuelta-en-la-pagina-1');
  });

  test('Complementaria - Un fallo del servidor muestra el error y permite reintentar', async ({
    page,
    request,
    evidence,
  }) => {
    const search = await loginAs(page, request, DEMO_ACCOUNTS.estudiante1);
    let failures = 1;
    await page.route(
      (url) => url.pathname === '/api/equipment',
      async (route) => {
        if (failures-- > 0) {
          await route.fulfill({
            status: 500,
            contentType: 'application/problem+json',
            body: JSON.stringify({ code: 'INTERNAL_ERROR', detail: 'Error inesperado', status: 500 }),
          });
        } else {
          await route.continue();
        }
      },
    );

    await search.setRange(day(1), day(2));
    await search.submit.click();
    await expect(search.error).toBeVisible();
    await expect(search.results).toHaveCount(0);
    await evidence('error-de-consulta-con-reintento');

    await search.retry.click();
    await expect(search.error).toHaveCount(0);
    await expect(search.results).toBeVisible();
    await evidence('reintento-exitoso');
  });
});
