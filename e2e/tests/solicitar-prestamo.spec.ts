import { type APIRequestContext, type Page } from '@playwright/test';

import { test, expect } from '../support/evidence';
import { DEMO_ACCOUNTS, seedPassword, type DemoAccount } from '../support/accounts';
import { apiLogin, bearer, createEquipment, listCategories, type ApiEquipment } from '../support/api';
import { backendNow, backendToday, installClock } from '../support/clock';
import { SQL_SKIP_REASON, insertLoan, plusDays, sqlAvailable, type SeedStatus } from '../support/sql';
import { LoanRequestPage } from '../pages/loan-request.page';
import { LoginPage } from '../pages/login.page';
import { MyRequestsPage } from '../pages/my-requests.page';
import { SearchPage } from '../pages/search.page';

test.use({ funcionalidad: 'solicitar-prestamo' });

// HU-04 (PLAB-15, PLAB-62). Cada ejecución crea sus equipos E2E-<marca>-... (ADMIN, por la API) y un estudiante nuevo
// por prueba (registro por la API): ninguna prueba depende de otra ni de las semillas, y nada se borra (A-7).
// Los préstamos en estados que la API aún no alcanza (APROBADO, ENTREGADO, VENCIDO, DEVUELTO, RECHAZADO...) se insertan
// por SQL en el stack desechable; sin SQL esos criterios se omiten con motivo. "Hoy" sale del reloj del BACKEND.
const runId = Date.now().toString(36);
const tag = `e2e-${runId}`;
const PASSWORD = 'Clave2024';

interface Problem {
  code: string;
  detail?: string;
  errors?: { field: string; message: string }[];
  items?: { equipmentId: number; name: string; requested: number; available: number }[];
}

interface LoanBody {
  id: number;
  status: string;
  startDate: string;
  endDate: string;
  closureNote: string | null;
  items: { equipmentId: number; quantity: number }[];
}

interface Student extends DemoAccount {
  password: string;
}

let adminToken: string;
let categoryId: number;
let today: string;
const day = (offset: number): string => plusDays(today, offset);
const eq: Record<string, ApiEquipment> = {};

async function newEquipment(
  request: APIRequestContext,
  key: string,
  name: string,
  units: number,
  status: 'DISPONIBLE' | 'MANTENIMIENTO' = 'DISPONIBLE',
): Promise<void> {
  eq[key] = await createEquipment(request, adminToken, {
    inventoryCode: `E2E-${runId}-${key}`.toUpperCase(),
    name: `${name} ${tag}`,
    categoryId,
    totalUnits: units,
    status,
  });
}

async function newStudent(request: APIRequestContext, label: string): Promise<Student> {
  const email = `e2e.${runId}.${label}@institucion.edu`;
  const response = await request.post('/api/auth/register', {
    data: { fullName: `Estudiante ${label}`, email, password: PASSWORD },
  });
  expect(response.status(), await response.text()).toBe(201);
  return { email, fullName: `Estudiante ${label}`, role: 'ESTUDIANTE', password: PASSWORD };
}

/** Inicia sesión en el navegador con el reloj alineado con el del backend y espera el catálogo. */
async function loginAs(page: Page, request: APIRequestContext, account: DemoAccount, password: string): Promise<SearchPage> {
  await installClock(page, await backendNow(request));
  const login = new LoginPage(page);
  await login.goto();
  await login.fill(account.email, password);
  const response = await login.submitAndWaitForResponse();
  expect(response.status()).toBe(200);
  await expect(page).toHaveURL(/\/catalog$/);
  const search = new SearchPage(page);
  await expect(search.page).toBeVisible();
  await expect(search.loading).toHaveCount(0);
  return search;
}

/** Catálogo -> "Solicitar" de un equipo: abre el formulario con el equipo en el carrito y el rango precargado. */
async function openRequestForm(page: Page, search: SearchPage, equipment: ApiEquipment, from: string, to: string): Promise<LoanRequestPage> {
  await search.open();
  await search.search({ q: equipment.name, from, to });
  await expect(search.requestLink(equipment.id)).toBeVisible();
  await search.requestLink(equipment.id).click();
  const form = new LoanRequestPage(page);
  await expect(form.page).toBeVisible();
  await expect(form.cartItem(equipment.id)).toBeVisible();
  return form;
}

async function postLoan(request: APIRequestContext, token: string, data: object): Promise<{ status: number; body: Problem & LoanBody }> {
  const response = await request.post('/api/loans', { headers: bearer(token), data });
  return { status: response.status(), body: (await response.json()) as Problem & LoanBody };
}

/** Sesión de API del estudiante. Reemplaza la sesión anterior de la misma cuenta: usar antes de abrir el navegador. */
const studentToken = (request: APIRequestContext, s: Student): Promise<string> => apiLogin(request, s, s.password);

function seedLoan(student: Student, status: SeedStatus, start: number, end: number, equipment = eq.SEED): number {
  return insertLoan({ equipmentId: equipment.id, quantity: 1, status, start: day(start), end: day(end), studentEmail: student.email });
}

test.describe('HU-04 Solicitud de préstamo', () => {
  test.beforeAll(async ({ request }) => {
    adminToken = await apiLogin(request, DEMO_ACCOUNTS.admin, seedPassword());
    categoryId = (await listCategories(request, adminToken)).find((c) => c.name === 'Audiovisual')?.id as number;
    today = backendToday(await backendNow(request));
    await newEquipment(request, 'OK', 'Cámara Solicitable', 20);
    await newEquipment(request, 'OK2', 'Trípode Solicitable', 20);
    await newEquipment(request, 'ONE', 'Proyector Una Unidad', 1);
    await newEquipment(request, 'MAINT', 'Parlante Mantenimiento', 5, 'MANTENIMIENTO');
    await newEquipment(request, 'TOGGLE', 'Micrófono Cambiante', 5);
    await newEquipment(request, 'SEED', 'Equipo Sembrado', 50);
  });

  test('CA1 - Solicitud correcta: nace SOLICITADO y aparece en mis solicitudes @smoke', async ({ page, request, evidence }) => {
    const student = await newStudent(request, 'ca1');
    const search = await loginAs(page, request, student, student.password);
    await evidence('catalogo-del-estudiante');

    const form = await openRequestForm(page, search, eq.OK, day(2), day(4));
    await expect(form.start).toHaveValue(day(2));
    await expect(form.end).toHaveValue(day(4));
    await form.quantity(eq.OK.id).fill('2');
    await evidence('formulario-con-2-unidades-y-rango');

    const response = await form.submitAndWait();
    expect(response.status()).toBe(201);
    const body = (await response.json()) as LoanBody;
    expect(body).toMatchObject({ status: 'SOLICITADO', startDate: day(2), endDate: day(4) });
    expect(body.items).toEqual([expect.objectContaining({ equipmentId: eq.OK.id, quantity: 2 })]);

    const mine = new MyRequestsPage(page);
    await expect(page).toHaveURL(new RegExp(`/loans/mine\\?created=${body.id}$`));
    await expect(mine.created).toContainText(`Solicitud #${body.id} creada`);
    await expect(mine.statusChip(body.id)).toHaveAttribute('data-status', 'SOLICITADO');
    await expect(mine.statusChip(body.id)).toHaveText('Solicitado');
    await expect(mine.card(body.id)).toContainText(`${eq.OK.name} x 2`);
    await evidence('solicitud-en-estado-solicitado-en-mis-solicitudes');
  });

  test('CA2 - Sin unidades suficientes muestra el detalle y no crea la solicitud', async ({ page, request, evidence }) => {
    const student = await newStudent(request, 'ca2');
    const api = await postLoan(request, await studentToken(request, student), {
      startDate: day(2),
      endDate: day(3),
      items: [{ equipmentId: eq.ONE.id, quantity: 2 }],
    });
    expect(api.status).toBe(409);
    expect(api.body.code).toBe('INSUFFICIENT_UNITS');
    expect(api.body.items).toEqual([{ equipmentId: eq.ONE.id, name: eq.ONE.name, requested: 2, available: 1 }]);

    const search = await loginAs(page, request, student, student.password);
    const form = await openRequestForm(page, search, eq.ONE, day(2), day(3));
    await expect(form.cartItem(eq.ONE.id)).toContainText('1 disponibles');
    await form.quantity(eq.ONE.id).fill('2');
    await evidence('pide-2-de-1-disponible');

    const response = await form.submitAndWait();
    expect(response.status()).toBe(409);
    const body = (await response.json()) as Problem;
    expect(body.code).toBe('INSUFFICIENT_UNITS');
    expect(body.items?.[0]).toMatchObject({ equipmentId: eq.ONE.id, requested: 2, available: 1 });
    await expect(form.itemError(eq.ONE.id)).toHaveText('Unidades insuficientes. Pediste 2. Disponibles: 1.');
    await expect(form.formError).toHaveAttribute('data-code', 'INSUFFICIENT_UNITS');
    await expect(form.formError).toContainText('Unidades insuficientes');
    await evidence('mensaje-unidades-insuficientes-con-disponibles');

    await page.getByTestId('loan-cancel').click();
    const mine = new MyRequestsPage(page);
    await expect(mine.empty).toBeVisible();
    await evidence('no-se-creo-ninguna-solicitud');
  });

  test('CA3 - Rango de 8 días muestra "El rango máximo es de 7 días" y no se envía', async ({ page, request, evidence }) => {
    const student = await newStudent(request, 'ca3');
    // Contrato del servidor (sin sesión de navegador aún): 400 VALIDATION_ERROR en endDate.
    const api = await postLoan(request, await studentToken(request, student), {
      startDate: day(1),
      endDate: day(8),
      items: [{ equipmentId: eq.OK.id, quantity: 1 }],
    });
    expect(api.status).toBe(400);
    expect(api.body.code).toBe('VALIDATION_ERROR');
    expect(api.body.errors).toEqual([{ field: 'endDate', message: 'El rango máximo es de 7 días' }]);

    const search = await loginAs(page, request, student, student.password);
    const form = await openRequestForm(page, search, eq.OK, day(1), day(3));
    let posts = 0;
    page.on('request', (r) => {
      if (r.method() === 'POST' && new URL(r.url()).pathname === '/api/loans') posts++;
    });
    await form.setRange(day(1), day(8));
    await evidence('rango-de-8-dias');
    await form.submit.click();

    await expect(form.endError).toHaveText('El rango máximo es de 7 días');
    expect(posts).toBe(0);
    await evidence('error-rango-maximo-7-dias');
  });

  test('CA4 - Rango de 7 días se acepta y crea la solicitud', async ({ page, request, evidence }) => {
    const student = await newStudent(request, 'ca4');
    const search = await loginAs(page, request, student, student.password);
    const form = await openRequestForm(page, search, eq.OK, day(1), day(7));
    await expect(form.end).toHaveValue(day(7));
    await evidence('rango-de-7-dias');

    const response = await form.submitAndWait();
    expect(response.status()).toBe(201);
    const body = (await response.json()) as LoanBody;
    expect(body).toMatchObject({ status: 'SOLICITADO', startDate: day(1), endDate: day(7) });
    const mine = new MyRequestsPage(page);
    await expect(mine.statusChip(body.id)).toHaveAttribute('data-status', 'SOLICITADO');
    await expect(page.getByTestId(`loan-dates-${body.id}`)).toBeVisible();
    await evidence('solicitud-de-7-dias-creada');
  });

  test('CA5 - Fecha fin anterior a inicio muestra el error y no se envía', async ({ page, request, evidence }) => {
    const student = await newStudent(request, 'ca5');
    const api = await postLoan(request, await studentToken(request, student), {
      startDate: day(4),
      endDate: day(2),
      items: [{ equipmentId: eq.OK.id, quantity: 1 }],
    });
    expect(api.status).toBe(400);
    expect(api.body.errors).toEqual([{ field: 'endDate', message: 'La fecha fin no puede ser anterior a la fecha inicio' }]);

    const search = await loginAs(page, request, student, student.password);
    const form = await openRequestForm(page, search, eq.OK, day(2), day(4));
    let posts = 0;
    page.on('request', (r) => {
      if (r.method() === 'POST' && new URL(r.url()).pathname === '/api/loans') posts++;
    });
    await form.setRange(day(4), day(2));
    await form.submit.click();

    await expect(form.endError).toHaveText('La fecha fin no puede ser anterior a la fecha inicio');
    expect(posts).toBe(0);
    await evidence('error-fin-anterior-a-inicio');
  });

  test('CA6 - Inicio en el pasado muestra "La fecha de inicio no puede ser anterior a hoy"', async ({ page, request, evidence }) => {
    const student = await newStudent(request, 'ca6');
    const api = await postLoan(request, await studentToken(request, student), {
      startDate: day(-1),
      endDate: day(1),
      items: [{ equipmentId: eq.OK.id, quantity: 1 }],
    });
    expect(api.status).toBe(400);
    expect(api.body.errors).toEqual([{ field: 'startDate', message: 'La fecha de inicio no puede ser anterior a hoy' }]);

    const search = await loginAs(page, request, student, student.password);
    const form = await openRequestForm(page, search, eq.OK, day(1), day(2));
    let posts = 0;
    page.on('request', (r) => {
      if (r.method() === 'POST' && new URL(r.url()).pathname === '/api/loans') posts++;
    });
    await form.setRange(day(-1), day(1));
    await form.submit.click();

    await expect(form.startError).toHaveText('La fecha de inicio no puede ser anterior a hoy');
    expect(posts).toBe(0);
    await evidence('error-inicio-en-el-pasado');
  });

  test('CA7 - Varios equipos y uno sin unidades: no se crea nada y B indica "Unidades insuficientes"', async ({ page, request, evidence }) => {
    const student = await newStudent(request, 'ca7');
    const api = await postLoan(request, await studentToken(request, student), {
      startDate: day(2),
      endDate: day(3),
      items: [
        { equipmentId: eq.OK.id, quantity: 1 },
        { equipmentId: eq.ONE.id, quantity: 2 },
      ],
    });
    expect(api.status).toBe(409);
    expect(api.body.code).toBe('INSUFFICIENT_UNITS');
    expect(api.body.items?.map((i) => i.equipmentId)).toEqual([eq.ONE.id]);

    const search = await loginAs(page, request, student, student.password);
    const form = await openRequestForm(page, search, eq.OK, day(2), day(3));
    await form.searchToAdd(eq.ONE.name);
    await expect(form.addResult(eq.ONE.id)).toBeVisible();
    await form.addButton(eq.ONE.id).click();
    await expect(form.cartItem(eq.ONE.id)).toBeVisible();
    await form.quantity(eq.ONE.id).fill('2');
    await evidence('carrito-con-a-y-b-sin-unidades');

    const response = await form.submitAndWait();
    expect(response.status()).toBe(409);
    await expect(form.itemError(eq.ONE.id)).toContainText('Unidades insuficientes');
    await expect(form.itemError(eq.OK.id)).toHaveCount(0);
    await evidence('b-indica-unidades-insuficientes');

    await page.getByTestId('loan-cancel').click();
    await expect(new MyRequestsPage(page).empty).toBeVisible();
    await evidence('no-se-creo-ninguna-parte-de-la-solicitud');
  });

  test('CA8 - Equipo en mantenimiento: no se puede solicitar y responde "Equipo no disponible"', async ({ page, request, evidence }) => {
    const student = await newStudent(request, 'ca8');
    const api = await postLoan(request, await studentToken(request, student), {
      startDate: day(2),
      endDate: day(3),
      items: [{ equipmentId: eq.MAINT.id, quantity: 1 }],
    });
    expect(api.status).toBe(409);
    expect(api.body.code).toBe('EQUIPMENT_UNAVAILABLE');
    expect(api.body.detail).toBe('Equipo no disponible');

    const search = await loginAs(page, request, student, student.password);
    await search.open();
    await search.search({ q: eq.MAINT.name, from: day(2), to: day(3) });
    await expect(search.card(eq.MAINT.id)).toBeVisible();
    await expect(search.requestLink(eq.MAINT.id)).toHaveCount(0);
    await evidence('catalogo-sin-boton-solicitar-en-mantenimiento');

    // El equipo pasa a mantenimiento después de armar el carrito: el servidor lo rechaza al enviar.
    const form = await openRequestForm(page, search, eq.TOGGLE, day(2), day(3));
    await form.searchToAdd(eq.MAINT.name);
    await expect(form.addResult(eq.MAINT.id)).toBeVisible();
    await expect(form.addButton(eq.MAINT.id)).toBeDisabled();
    const current = (await (await request.get(`/api/equipment/${eq.TOGGLE.id}`, { headers: bearer(adminToken) })).json()) as ApiEquipment;
    const put = await request.put(`/api/equipment/${eq.TOGGLE.id}`, {
      headers: bearer(adminToken),
      data: { ...current, status: 'MANTENIMIENTO' },
    });
    expect(put.status(), await put.text()).toBe(200);
    await form.submit.click();

    await expect(form.formError).toHaveAttribute('data-code', 'EQUIPMENT_UNAVAILABLE');
    await expect(form.formError).toContainText('Equipo no disponible');
    await evidence('mensaje-equipo-no-disponible');

    // Se devuelve a DISPONIBLE para no afectar a otras ejecuciones del mismo equipo.
    const updated = (await (await request.get(`/api/equipment/${eq.TOGGLE.id}`, { headers: bearer(adminToken) })).json()) as ApiEquipment;
    const restore = await request.put(`/api/equipment/${eq.TOGGLE.id}`, {
      headers: bearer(adminToken),
      data: { ...updated, status: 'DISPONIBLE' },
    });
    expect(restore.status()).toBe(200);
  });

  test('CA9 - Cantidad 0 muestra "La cantidad debe ser al menos 1" y no crea la solicitud', async ({ page, request, evidence }) => {
    const student = await newStudent(request, 'ca9');
    const api = await postLoan(request, await studentToken(request, student), {
      startDate: day(2),
      endDate: day(3),
      items: [{ equipmentId: eq.OK.id, quantity: 0 }],
    });
    expect(api.status).toBe(400);
    expect(api.body.code).toBe('VALIDATION_ERROR');
    expect(api.body.errors).toEqual([{ field: 'items[0].quantity', message: 'La cantidad debe ser al menos 1' }]);

    const search = await loginAs(page, request, student, student.password);
    const form = await openRequestForm(page, search, eq.OK, day(2), day(3));
    let posts = 0;
    page.on('request', (r) => {
      if (r.method() === 'POST' && new URL(r.url()).pathname === '/api/loans') posts++;
    });
    await form.quantity(eq.OK.id).fill('0');
    await form.submit.click();

    await expect(form.itemError(eq.OK.id)).toHaveText('La cantidad debe ser al menos 1');
    expect(posts).toBe(0);
    await evidence('error-cantidad-minima');
  });

  test('CA10 - La solicitud SOLICITADO se ve en la lista de mis solicitudes con su estado', async ({ page, request, evidence }) => {
    test.skip(!sqlAvailable(), SQL_SKIP_REASON);
    const student = await newStudent(request, 'ca10');
    const id = seedLoan(student, 'SOLICITADO', 3, 4);
    await loginAs(page, request, student, student.password);
    const mine = new MyRequestsPage(page);
    await mine.open();

    await expect(mine.list).toBeVisible();
    await expect(mine.statusChip(id)).toHaveAttribute('data-status', 'SOLICITADO');
    await expect(mine.statusChip(id)).toHaveText('Solicitado');
    await evidence('lista-con-solicitud-solicitado');
  });

  test('CA11 - Una solicitud rechazada muestra su estado y el motivo', async ({ page, request, evidence }) => {
    test.skip(!sqlAvailable(), SQL_SKIP_REASON);
    const student = await newStudent(request, 'ca11');
    const id = seedLoan(student, 'NO_RECOGIDO', -2, -1);
    // Detalle del titular por la API: estado y motivo visibles.
    const detail = await request.get(`/api/loans/${id}`, { headers: bearer(await studentToken(request, student)) });
    expect(detail.status()).toBe(200);
    expect(await detail.json()).toMatchObject({ status: 'RECHAZADO', closureNote: 'No recogido' });

    await loginAs(page, request, student, student.password);
    const mine = new MyRequestsPage(page);
    await mine.open();
    await expect(mine.statusChip(id)).toHaveAttribute('data-status', 'RECHAZADO');
    await expect(mine.reason(id)).toHaveText('Motivo: No recogido');
    await evidence('rechazada-con-motivo');
  });

  test('CA12 - El tercer préstamo en curso se permite', async ({ page, request, evidence }) => {
    test.skip(!sqlAvailable(), SQL_SKIP_REASON);
    const student = await newStudent(request, 'ca12');
    seedLoan(student, 'SOLICITADO', 5, 6);
    seedLoan(student, 'APROBADO', 1, 2);
    const search = await loginAs(page, request, student, student.password);
    const form = await openRequestForm(page, search, eq.OK, day(2), day(3));
    await expect(form.warning).toHaveCount(0);
    await evidence('con-2-en-curso-sin-aviso-de-limite');

    const response = await form.submitAndWait();
    expect(response.status()).toBe(201);
    const body = (await response.json()) as LoanBody;
    expect(body.status).toBe('SOLICITADO');
    const mine = new MyRequestsPage(page);
    await expect(mine.statusChip(body.id)).toHaveAttribute('data-status', 'SOLICITADO');
    await expect(mine.list.locator('[data-testid^="loan-card-"]')).toHaveCount(3);
    await evidence('tercer-prestamo-en-curso-creado');
  });

  test('CA13 - El cuarto préstamo en curso se bloquea con "Ya tienes 3 préstamos en curso"', async ({ page, request, evidence }) => {
    test.skip(!sqlAvailable(), SQL_SKIP_REASON);
    const student = await newStudent(request, 'ca13');
    seedLoan(student, 'SOLICITADO', 5, 6);
    seedLoan(student, 'APROBADO', 1, 2);
    seedLoan(student, 'ENTREGADO', -1, 1);
    const eligibility = await request.get('/api/loans/mine/eligibility', { headers: bearer(await studentToken(request, student)) });
    expect(await eligibility.json()).toEqual({ inProgressCount: 3, limit: 3, hasOverdueLoan: false });

    const search = await loginAs(page, request, student, student.password);
    const form = await openRequestForm(page, search, eq.OK, day(2), day(3));
    await expect(form.warning).toHaveText('Ya tienes 3 préstamos en curso');
    await evidence('aviso-de-limite-alcanzado');

    const response = await form.submitAndWait();
    expect(response.status()).toBe(409);
    expect(((await response.json()) as Problem).code).toBe('LOAN_LIMIT_REACHED');
    await expect(form.formError).toHaveAttribute('data-code', 'LOAN_LIMIT_REACHED');
    await expect(form.formError).toContainText('Ya tienes 3 préstamos en curso');
    await evidence('rechazo-limite-3-prestamos');

    await page.getByTestId('loan-request-view-mine').click();
    await expect(new MyRequestsPage(page).list.locator('[data-testid^="loan-card-"]')).toHaveCount(3);
    await evidence('sigue-con-3-solicitudes-ninguna-nueva');
  });

  for (const [ca, status, label] of [
    ['CA14', 'DEVUELTO', 'devuelto'],
    ['CA15', 'NO_RECOGIDO', 'rechazado'],
    ['CA16', 'CANCELADO', 'cancelado'],
  ] as const) {
    test(`${ca} - Un préstamo ${label} libera cupo y la nueva solicitud se crea`, async ({ page, request, evidence }) => {
      test.skip(!sqlAvailable(), SQL_SKIP_REASON);
      const student = await newStudent(request, ca.toLowerCase());
      seedLoan(student, 'SOLICITADO', 5, 6);
      seedLoan(student, 'APROBADO', 1, 2);
      const released = seedLoan(student, status, status === 'CANCELADO' ? 3 : -3, status === 'CANCELADO' ? 4 : -2);
      const search = await loginAs(page, request, student, student.password);
      const form = await openRequestForm(page, search, eq.OK, day(2), day(3));
      await expect(form.warning).toHaveCount(0);
      await evidence(`con-2-en-curso-y-uno-${label}`);

      const response = await form.submitAndWait();
      expect(response.status()).toBe(201);
      const body = (await response.json()) as LoanBody;
      const mine = new MyRequestsPage(page);
      await expect(mine.statusChip(body.id)).toHaveAttribute('data-status', 'SOLICITADO');
      await expect(mine.card(released)).toBeVisible();
      await evidence('nueva-solicitud-creada');
    });
  }

  test('Complementaria - Con un préstamo VENCIDO sin devolver no se puede solicitar (OVERDUE_LOAN_PENDING)', async ({ page, request, evidence }) => {
    test.skip(!sqlAvailable(), SQL_SKIP_REASON);
    const student = await newStudent(request, 'overdue');
    seedLoan(student, 'VENCIDO', -5, -2);
    const eligibility = await request.get('/api/loans/mine/eligibility', { headers: bearer(await studentToken(request, student)) });
    expect(await eligibility.json()).toEqual({ inProgressCount: 1, limit: 3, hasOverdueLoan: true });

    const search = await loginAs(page, request, student, student.password);
    const form = await openRequestForm(page, search, eq.OK, day(2), day(3));
    await expect(form.warning).toHaveText('Tienes un préstamo vencido pendiente de devolución');
    await evidence('aviso-de-prestamo-vencido');

    const response = await form.submitAndWait();
    expect(response.status()).toBe(409);
    expect(((await response.json()) as Problem).code).toBe('OVERDUE_LOAN_PENDING');
    await expect(form.formError).toHaveAttribute('data-code', 'OVERDUE_LOAN_PENDING');
    await expect(form.formError).toContainText('Tienes un préstamo vencido pendiente de devolución');
    await evidence('solicitud-bloqueada-por-vencido');
  });

  test('Complementaria - El detalle de un préstamo ajeno responde 404 a un ESTUDIANTE', async ({ page, request, evidence }) => {
    const owner = await newStudent(request, 'owner');
    const other = await newStudent(request, 'other');
    const created = await postLoan(request, await studentToken(request, owner), {
      startDate: day(2),
      endDate: day(3),
      items: [{ equipmentId: eq.OK.id, quantity: 1 }],
    });
    expect(created.status).toBe(201);

    const otherToken = await studentToken(request, other);
    const foreign = await request.get(`/api/loans/${created.body.id}`, { headers: bearer(otherToken) });
    expect(foreign.status()).toBe(404);
    expect(((await foreign.json()) as Problem).code).toBe('LOAN_NOT_FOUND');
    const missing = await request.get('/api/loans/999999999', { headers: bearer(otherToken) });
    expect(missing.status()).toBe(404);
    expect(((await missing.json()) as Problem).code).toBe('LOAN_NOT_FOUND');

    await loginAs(page, request, other, other.password);
    const mine = new MyRequestsPage(page);
    await mine.open();
    await expect(mine.empty).toBeVisible();
    await expect(mine.card(created.body.id)).toHaveCount(0);
    await evidence('el-ajeno-no-aparece-en-mis-solicitudes');
  });

  test('Complementaria - Un ENCARGADO no puede solicitar: la API responde 403 y la pantalla niega el acceso', async ({ page, request, evidence }) => {
    const token = await apiLogin(request, DEMO_ACCOUNTS.encargado1, seedPassword());
    const post = await request.post('/api/loans', {
      headers: bearer(token),
      data: { startDate: day(2), endDate: day(3), items: [{ equipmentId: eq.OK.id, quantity: 1 }] },
    });
    expect(post.status()).toBe(403);
    for (const path of ['/api/loans/mine', '/api/loans/mine/eligibility']) {
      expect((await request.get(path, { headers: bearer(token) })).status(), path).toBe(403);
    }

    await loginAs(page, request, DEMO_ACCOUNTS.encargado1, seedPassword());
    await expect(page.getByTestId('nav-loans')).toHaveCount(0);
    await evidence('encargado-sin-menu-de-mis-prestamos');
    // Navegación dentro de la SPA (conserva la sesión en memoria) hacia una ruta exclusiva del ESTUDIANTE.
    await page.evaluate(() => {
      window.history.pushState({}, '', '/loans/new');
      window.dispatchEvent(new PopStateEvent('popstate'));
    });
    await expect(page.getByTestId('page-access-denied')).toBeVisible();
    await expect(page.getByTestId('page-loan-request')).toHaveCount(0);
    await evidence('acceso-denegado-al-formulario');
  });

  test('Complementaria - El filtro por estado de mis solicitudes envía status y ordena por fecha de inicio', async ({ page, request, evidence }) => {
    test.skip(!sqlAvailable(), SQL_SKIP_REASON);
    const student = await newStudent(request, 'filter');
    const solicitado = seedLoan(student, 'SOLICITADO', 6, 7);
    const aprobado = seedLoan(student, 'APROBADO', 3, 4);
    const devuelto = seedLoan(student, 'DEVUELTO', -6, -5);
    const cancelado = seedLoan(student, 'CANCELADO', 5, 6);

    await installClock(page, await backendNow(request));
    const loginPage = new LoginPage(page);
    await loginPage.goto();
    await loginPage.fill(student.email, student.password);
    await loginPage.submitAndWaitForResponse();
    await expect(page).toHaveURL(/\/catalog$/);
    const mine = new MyRequestsPage(page);
    const [first] = await Promise.all([
      page.waitForResponse((r) => new URL(r.url()).pathname === '/api/loans/mine' && r.request().method() === 'GET'),
      page.getByTestId('nav-loans').click(),
    ]);
    // 'sort=startDate,desc' lo acepta el servidor: no hay VALIDATION_ERROR.
    expect(first.status()).toBe(200);
    expect(new URL(first.url()).searchParams.get('sort')).toBe('startDate,desc');
    await expect(mine.loading).toHaveCount(0);
    await expect(mine.error).toHaveCount(0);
    const ids = await mine.list.locator('[data-testid^="loan-card-"]').evaluateAll((els) =>
      els.map((e) => Number(e.getAttribute('data-testid')?.replace('loan-card-', ''))),
    );
    expect(ids).toEqual([solicitado, cancelado, aprobado, devuelto]);
    await evidence('todas-ordenadas-por-fecha-de-inicio-descendente');

    const filtered = await mine.filterBy('APROBADO');
    expect(filtered.status()).toBe(200);
    expect(new URL(filtered.url()).searchParams.get('status')).toBe('APROBADO');
    await expect(mine.list.locator('[data-testid^="loan-card-"]')).toHaveCount(1);
    await expect(mine.statusChip(aprobado)).toHaveAttribute('data-status', 'APROBADO');
    await evidence('filtrado-por-aprobado');

    await mine.filterBy('ENTREGADO');
    await expect(mine.empty).toHaveText('No tienes solicitudes con ese estado.');
    await evidence('filtro-sin-resultados');

    await mine.filterBy('');
    await expect(mine.list.locator('[data-testid^="loan-card-"]')).toHaveCount(4);
    await evidence('filtro-limpio-muestra-todas');
  });
});
