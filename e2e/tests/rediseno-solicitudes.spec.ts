import { type APIRequestContext, type Page } from '@playwright/test';

import { test, expect } from '../support/evidence';
import { DEMO_ACCOUNTS, seedPassword } from '../support/accounts';
import { apiLogin, bearer, createEquipment, listCategories, type ApiEquipment } from '../support/api';
import { backendNow, backendToday, installClock } from '../support/clock';
import { SQL_SKIP_REASON, insertLoan, plusDays, sqlAvailable, type SeedStatus } from '../support/sql';
import { LoanRequestPage } from '../pages/loan-request.page';
import { LoginPage } from '../pages/login.page';
import { MyRequestsPage } from '../pages/my-requests.page';
import { SearchPage } from '../pages/search.page';
import {
  VIEWPORTS,
  expectFocusVisible,
  expectNoHorizontalScroll,
  expectTapTargets,
} from '../support/responsive';

test.use({ funcionalidad: 'rediseno-solicitudes' });

// HU-UI-06 (solicitud de préstamo) y HU-UI-07 (mis solicitudes). Equipos propios de la ejecución (marca en el nombre) y un
// estudiante nuevo por prueba. Los préstamos en estados que la API no alcanza se siembran por SQL (stack desechable).
const runId = Date.now().toString(36);
const tag = `rds-${runId}`;
const PASSWORD = 'Clave2024';

let adminToken: string;
let today: string;
let categoryId: number;
const eq: Record<'A' | 'B' | 'C' | 'ONE' | 'SEED', ApiEquipment> = {} as never;
let studentCounter = 0;
const day = (offset: number): string => plusDays(today, offset);
const dmy = (iso: string): string => iso.split('-').reverse().join('/');

interface Student {
  email: string;
  fullName: string;
  role: 'ESTUDIANTE';
  password: string;
}

async function newStudent(request: APIRequestContext): Promise<Student> {
  studentCounter += 1;
  const email = `e2e.${runId}.sol${studentCounter}@institucion.edu`;
  const response = await request.post('/api/auth/register', {
    data: { fullName: `Estudiante sol${studentCounter}`, email, password: PASSWORD },
  });
  expect(response.status(), await response.text()).toBe(201);
  return { email, fullName: `Estudiante sol${studentCounter}`, role: 'ESTUDIANTE', password: PASSWORD };
}

async function signIn(page: Page, request: APIRequestContext, student: Student): Promise<SearchPage> {
  await installClock(page, await backendNow(request));
  const login = new LoginPage(page);
  await login.goto();
  await login.fill(student.email, student.password);
  const response = await login.submitAndWaitForResponse();
  expect(response.status()).toBe(200);
  await expect(page).toHaveURL(/\/catalog$/);
  const search = new SearchPage(page);
  await expect(search.page).toBeVisible();
  await expect(search.loading).toHaveCount(0);
  return search;
}

/** Catálogo -> "Solicitar" del equipo: abre el formulario con el equipo en el carrito y el rango precargado. */
async function openRequestForm(page: Page, search: SearchPage, equipment: ApiEquipment, from: string, to: string): Promise<LoanRequestPage> {
  // El inicio de sesión ya deja el catálogo abierto; por debajo de 768 px el panel de filtros llega plegado.
  const toggle = page.getByTestId('search-filters-toggle');
  if ((await toggle.isVisible()) && (await toggle.getAttribute('aria-expanded')) !== 'true') await toggle.click();
  await search.search({ q: equipment.name, from, to });
  await expect(search.requestLink(equipment.id)).toBeVisible();
  await search.requestLink(equipment.id).click();
  const form = new LoanRequestPage(page);
  await expect(form.page).toBeVisible();
  await expect(form.cartItem(equipment.id)).toBeVisible();
  await expect(page.getByTestId('loan-cart-loading')).toHaveCount(0);
  return form;
}

/** Abre "Mis solicitudes" por el menú (en móvil hay que desplegarlo primero). */
async function openMine(page: Page): Promise<MyRequestsPage> {
  const toggle = page.getByTestId('menu-toggle');
  if (await toggle.isVisible()) await toggle.click();
  await page.getByTestId('nav-loans').click();
  const mine = new MyRequestsPage(page);
  await expect(mine.page).toBeVisible();
  await expect(mine.loading).toHaveCount(0);
  return mine;
}

async function newEquipment(request: APIRequestContext, key: keyof typeof eq, name: string, units: number): Promise<void> {
  eq[key] = await createEquipment(request, adminToken, {
    inventoryCode: `RDS-${runId}-${key}`.toUpperCase(),
    name: `${name} ${tag}`,
    categoryId,
    totalUnits: units,
    status: 'DISPONIBLE',
  });
}

const seed = (student: Student, status: SeedStatus, start: number, end: number): number =>
  insertLoan({ equipmentId: eq.SEED.id, quantity: 1, status, start: day(start), end: day(end), studentEmail: student.email });

test.describe('HU-UI-06 y HU-UI-07 Solicitud de préstamo y Mis solicitudes', () => {
  test.beforeAll(async ({ request }) => {
    adminToken = await apiLogin(request, DEMO_ACCOUNTS.admin, seedPassword());
    categoryId = (await listCategories(request, adminToken))[0].id;
    today = backendToday(await backendNow(request));
    await newEquipment(request, 'A', 'Cámara redisenada', 20);
    await newEquipment(request, 'B', 'Trípode redisenado', 20);
    await newEquipment(request, 'C', 'Micrófono redisenado', 20);
    await newEquipment(request, 'ONE', 'Proyector unico', 1);
    await newEquipment(request, 'SEED', 'Equipo sembrado', 50);
  });

  for (const vp of VIEWPORTS) {
    test(`CA1 - Formulario con tres equipos: orden, filas apiladas y sin desplazamiento a ${vp.name} px`, async ({ page, request, evidence }) => {
      const student = await newStudent(request);
      await page.setViewportSize(vp);
      const search = await signIn(page, request, student);
      const form = await openRequestForm(page, search, eq.A, day(2), day(4));
      await form.searchToAdd(tag);
      for (const key of ['B', 'C'] as const) {
        await expect(form.addResult(eq[key].id)).toBeVisible();
        await form.addButton(eq[key].id).click();
        await expect(form.cartItem(eq[key].id)).toBeVisible();
      }
      await expect(form.addButton(eq.A.id)).toBeDisabled();

      // RN-UI-06.1: fechas, búsqueda para añadir, equipos solicitados, botón de envío.
      const y = async (id: string): Promise<number> => (await page.getByTestId(id).boundingBox())!.y;
      const ys = [await y('loan-start'), await y('loan-add'), await y('loan-cart'), await y('loan-submit')];
      expect([...ys].sort((a, b) => a - b)).toEqual(ys);
      await expect(page.getByTestId('loan-condition-range')).toHaveText('El rango máximo es de 7 días');
      await expect(page.getByTestId('loan-condition-limit')).toHaveText('Máximo 3 préstamos en curso');
      await expect(form.submit).toHaveText('Enviar solicitud');

      await expectNoHorizontalScroll(page);
      if (vp.width < 768) {
        await expectTapTargets(page, form.page);
        // Cada fila se apila: el campo de cantidad queda debajo del nombre.
        const nameBox = (await page.getByTestId(`cart-item-name-${eq.B.id}`).boundingBox())!;
        const qtyBox = (await form.quantity(eq.B.id).boundingBox())!;
        expect(qtyBox.y).toBeGreaterThan(nameBox.y + nameBox.height - 1);
      } else {
        const nameBox = (await page.getByTestId(`cart-item-name-${eq.B.id}`).boundingBox())!;
        const qtyBox = (await form.quantity(eq.B.id).boundingBox())!;
        expect(qtyBox.y + qtyBox.height).toBeGreaterThan(nameBox.y);
      }
      await evidence(`${vp.name} px con tres equipos`);
    });
  }

  test('CA2 - Con errores el foco pasa al primer campo inválido, enlazado a su mensaje', async ({ page, request, evidence }) => {
    const student = await newStudent(request);
    await page.setViewportSize({ width: 360, height: 800 });
    const search = await signIn(page, request, student);
    const form = await openRequestForm(page, search, eq.A, day(2), day(4));

    await form.end.fill(day(12));
    await form.quantity(eq.A.id).fill('0');
    await form.submit.click();
    await expect(form.endError).toHaveText('El rango máximo es de 7 días');
    await expect(form.end).toHaveAttribute('aria-invalid', 'true');
    await expect(form.end).toHaveAttribute('aria-describedby', 'loan-end-error');
    await expect(form.end).toBeFocused();
    await evidence('foco-en-la-fecha-fin-invalida');

    await form.end.fill(day(4));
    await form.submit.click();
    await expect(form.itemError(eq.A.id)).toHaveText('La cantidad debe ser al menos 1');
    await expect(form.quantity(eq.A.id)).toHaveAttribute('aria-invalid', 'true');
    await expect(form.quantity(eq.A.id)).toHaveAttribute('aria-describedby', `cart-error-${eq.A.id}`);
    await expect(form.quantity(eq.A.id)).toBeFocused();
    await evidence('foco-en-la-cantidad-invalida');

    await page.getByTestId(`cart-remove-${eq.A.id}`).click();
    await form.submit.click();
    await expect(form.cartError).toHaveText('Agrega al menos un equipo a la solicitud');
    await expect(form.addQuery).toHaveAttribute('aria-invalid', 'true');
    await expect(form.addQuery).toHaveAttribute('aria-describedby', 'loan-cart-error');
    await expect(form.addQuery).toBeFocused();
    await expectFocusVisible(page);
    await evidence('carrito-vacio-con-foco-en-la-busqueda');
  });

  test('CA3 - Unidades insuficientes: detalle junto al equipo y error general con su código', async ({ page, request, evidence }) => {
    const student = await newStudent(request);
    await page.setViewportSize({ width: 360, height: 800 });
    const search = await signIn(page, request, student);
    const form = await openRequestForm(page, search, eq.ONE, day(2), day(3));
    await form.quantity(eq.ONE.id).fill('2');
    const response = await form.submitAndWait();
    expect(response.status()).toBe(409);
    await expect(form.itemError(eq.ONE.id)).toHaveText('Unidades insuficientes. Pediste 2. Disponibles: 1.');
    await expect(form.formError).toHaveAttribute('data-code', 'INSUFFICIENT_UNITS');
    await expect(form.formError).toHaveAttribute('role', 'alert');
    await expect(form.quantity(eq.ONE.id)).toHaveAttribute('aria-invalid', 'true');
    await expect(form.quantity(eq.ONE.id)).toBeFocused();
    await expect(page.getByTestId('loan-request-view-mine')).toHaveCount(0);
    await expectNoHorizontalScroll(page);
    await evidence('unidades-insuficientes-a-360-px');
  });

  test('CA4 - Límite de 3 préstamos: error con enlace "Ver mis solicitudes"', async ({ page, request, evidence }) => {
    const student = await newStudent(request);
    const token = await apiLogin(request, student, student.password);
    for (let i = 0; i < 3; i += 1) {
      const created = await request.post('/api/loans', {
        headers: bearer(token),
        data: { startDate: day(2), endDate: day(3), items: [{ equipmentId: eq.SEED.id, quantity: 1 }] },
      });
      expect(created.status(), await created.text()).toBe(201);
    }
    await page.setViewportSize({ width: 1024, height: 768 });
    const search = await signIn(page, request, student);
    const form = await openRequestForm(page, search, eq.A, day(2), day(3));
    await expect(form.warning).toHaveText('Ya tienes 3 préstamos en curso');
    await expect(form.warning).toHaveAttribute('role', 'status');
    await expect(form.warning.locator('a')).toHaveCount(0);
    await expect(form.warning).toBeInViewport();

    const response = await form.submitAndWait();
    expect(response.status()).toBe(409);
    await expect(form.formError).toHaveAttribute('data-code', 'LOAN_LIMIT_REACHED');
    await expect(page.getByTestId('loan-request-view-mine')).toHaveText('Ver mis solicitudes');
    await expectNoHorizontalScroll(page);
    await evidence('limite-alcanzado-con-enlace');
    await page.getByTestId('loan-request-view-mine').click();
    await expect(new MyRequestsPage(page).page).toBeVisible();
  });

  test('CA5 - Aviso por préstamo vencido: informativo, con role=status y visible sin desplazarse a 1024 px', async ({ page, request, evidence }) => {
    test.skip(!sqlAvailable(), SQL_SKIP_REASON);
    const student = await newStudent(request);
    seed(student, 'VENCIDO', -6, -3);
    await page.setViewportSize({ width: 1024, height: 768 });
    const search = await signIn(page, request, student);
    const form = await openRequestForm(page, search, eq.A, day(2), day(3));
    await expect(form.warning).toHaveText('Tienes un préstamo vencido pendiente de devolución');
    await expect(form.warning).toHaveAttribute('role', 'status');
    await expect(form.warning.locator('a')).toHaveCount(0);
    await expect(form.warning).toBeInViewport();
    await expectNoHorizontalScroll(page);
    await evidence('aviso-de-prestamo-vencido');
  });

  for (const vp of VIEWPORTS) {
    test(`CA6 - Mis solicitudes: ${vp.width < 768 ? 'filas apiladas' : 'tabla'}, fecha fin solo en ENTREGADO y VENCIDO, sin desplazamiento a ${vp.name} px`, async ({ page, request, evidence }) => {
      test.skip(!sqlAvailable(), SQL_SKIP_REASON);
      const student = await newStudent(request);
      const ids = {
        entregado: seed(student, 'ENTREGADO', -1, 2),
        vencido: seed(student, 'VENCIDO', -6, -3),
        aprobado: seed(student, 'APROBADO', 3, 5),
        solicitado: seed(student, 'SOLICITADO', 4, 6),
        rechazado: seed(student, 'NO_RECOGIDO', -4, -2),
        cancelado: seed(student, 'CANCELADO', 5, 6),
      };
      await page.setViewportSize(vp);
      await signIn(page, request, student);
      const mine = await openMine(page);
      await expect(mine.list.locator('[data-testid^="loan-card-"]')).toHaveCount(6);

      const expectedStatus: Record<string, string> = {
        entregado: 'ENTREGADO',
        vencido: 'VENCIDO',
        aprobado: 'APROBADO',
        solicitado: 'SOLICITADO',
        rechazado: 'RECHAZADO',
        cancelado: 'CANCELADO',
      };
      for (const [key, id] of Object.entries(ids)) {
        await expect(mine.statusChip(id)).toHaveAttribute('data-status', expectedStatus[key]);
      }
      await expect(mine.statusChip(ids.entregado)).toHaveText('Entregado');
      await expect(page.getByTestId(`loan-dates-${ids.entregado}`)).toHaveText(`Del ${dmy(day(-1))} al ${dmy(day(2))}`);
      await expect(page.getByTestId(`loan-end-date-${ids.entregado}`)).toHaveText(`Fecha fin: ${dmy(day(2))}`);
      await expect(page.getByTestId(`loan-end-date-${ids.vencido}`)).toHaveText(`Fecha fin: ${dmy(day(-3))}`);
      for (const key of ['aprobado', 'solicitado', 'rechazado', 'cancelado'] as const) {
        await expect(page.getByTestId(`loan-end-date-${ids[key]}`)).toHaveCount(0);
      }
      await expect(mine.reason(ids.rechazado)).toContainText('Motivo:');
      await expect(mine.reason(ids.cancelado)).toContainText('Motivo:');
      await expect(page.getByTestId('my-requests-new')).toBeVisible();

      const stacked = vp.width < 768;
      await expect(mine.list).toHaveClass(/table-stack/);
      const headBox = await mine.list.locator('thead').boundingBox();
      if (stacked) expect(headBox?.width ?? 0).toBeLessThanOrEqual(1);
      else expect(headBox?.width ?? 0).toBeGreaterThan(100);
      await expect(mine.list.locator('tbody tr')).toHaveCount(6);
      await expect(mine.card(ids.rechazado).locator('td[data-label="Motivo"]')).toContainText('Motivo:');
      await expect(mine.card(ids.aprobado).locator('td[data-label="Motivo"]')).toHaveText('');
      await expectNoHorizontalScroll(page);
      if (vp.width < 768) await expectTapTargets(page, mine.page);
      await evidence(`${vp.name} px con seis solicitudes`);
    });
  }

  test('CA7 - Filtro por estado, lista vacía con "Nueva solicitud" y paginador conservado', async ({ page, request, evidence }) => {
    test.skip(!sqlAvailable(), SQL_SKIP_REASON);
    const student = await newStudent(request);
    for (let i = 0; i < 11; i += 1) seed(student, 'DEVUELTO', -20 - i, -19 - i);
    seed(student, 'SOLICITADO', 4, 5);
    await page.setViewportSize({ width: 360, height: 800 });
    await signIn(page, request, student);
    const mine = await openMine(page);
    await expect(page.getByTestId('my-requests-page-info')).toHaveText('Página 1 de 2');
    await expect(page.getByTestId('my-requests-prev')).toBeDisabled();
    await page.getByTestId('my-requests-next').click();
    await expect(page.getByTestId('my-requests-page-info')).toHaveText('Página 2 de 2');
    await expect(page.getByTestId('my-requests-next')).toBeDisabled();
    await expectNoHorizontalScroll(page);
    await evidence('paginador-pagina-2');

    await mine.filterBy('CANCELADO');
    await expect(mine.empty).toHaveText('No tienes solicitudes con ese estado.');
    await expect(page.getByTestId('my-requests-new')).toBeVisible();
    await expectTapTargets(page, mine.page);
    await evidence('filtro-sin-coincidencias');
  });

  test('CA8 - Sin solicitudes: texto actual y enlace "Nueva solicitud" bien visible', async ({ page, request, evidence }) => {
    const student = await newStudent(request);
    await page.setViewportSize({ width: 360, height: 800 });
    await signIn(page, request, student);
    const mine = await openMine(page);
    await expect(mine.empty).toHaveText('Aún no tienes solicitudes. Busca un equipo en el catálogo para pedir tu primer préstamo.');
    await expect(page.getByTestId('my-requests-new')).toBeInViewport();
    await expectNoHorizontalScroll(page);
    await evidence('lista-vacia');
  });

  test('CA9 - Banner de solicitud creada tras el envío', async ({ page, request, evidence }) => {
    const student = await newStudent(request);
    await page.setViewportSize({ width: 768, height: 1024 });
    const search = await signIn(page, request, student);
    const form = await openRequestForm(page, search, eq.A, day(2), day(3));
    const response = await form.submitAndWait();
    expect(response.status()).toBe(201);
    const body = (await response.json()) as { id: number };
    const mine = new MyRequestsPage(page);
    await expect(mine.created).toContainText(`Solicitud #${body.id} creada`);
    await expect(mine.created).toHaveAttribute('role', 'status');
    await expect(mine.statusChip(body.id)).toHaveText('Solicitado');
    await expect(page.getByTestId(`loan-end-date-${body.id}`)).toHaveCount(0);
    await expectNoHorizontalScroll(page);
    await evidence('solicitud-creada');
  });
});
