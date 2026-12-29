import { type APIRequestContext, type APIResponse, type Page } from '@playwright/test';

import { test, expect } from '../support/evidence';
import { DEMO_ACCOUNTS, seedPassword, type DemoAccount } from '../support/accounts';
import { apiLogin, bearer, createEquipment, listCategories, type ApiEquipment } from '../support/api';
import { backendNow, backendToday, installClock } from '../support/clock';
import { expectNoHorizontalScroll } from '../support/responsive';
import { SQL_SKIP_REASON, insertLoan, plusDays, setTotalUnits, sqlAvailable } from '../support/sql';
import { AppShell } from '../pages/app-shell.page';
import { DeliveriesPage } from '../pages/deliveries.page';
import { LoginPage } from '../pages/login.page';
import { MyRequestsPage } from '../pages/my-requests.page';

test.use({ funcionalidad: 'entregar-equipos' });

// HU-05b (PLAB-20; PLAB-75 backend, PLAB-76 frontend, PLAB-77 pruebas). Cada ejecucion crea sus equipos E2E-<marca>-... (ADMIN,
// por la API) y estudiantes nuevos (registro por la API). Nada se borra (A-7). Las sesiones son unicas por cuenta: el navegador
// usa encargado1; la API usa encargado2 y el ADMIN. Las fechas salen del reloj del BACKEND (perfil e2e: arranca a las 09:00 de
// hoy en Bogota). Los prestamos APROBADO que la API aun no deja crear con plazos arbitrarios se siembran por SQL (support/sql.ts);
// los plazos sembrados terminan hoy a las 17:00 para que la ventana siga abierta durante toda la ejecucion.
//
// Caso nocturno: el reloj del backend avanza desde su arranque, asi que "fuera de horario" (17:01) corre contra una copia del
// stack con reloj fijo de arranque a las 17:01 (E2E_BASE_URL_NOCHE, prestalab.clock.fixed-start). Sin esa URL se omite con motivo.
const runId = Date.now().toString(36);
const tag = `e2e-${runId}`;
const PASSWORD = 'Clave2024';
const NOCHE_URL = process.env.E2E_BASE_URL_NOCHE;

const ENCARGADO2: DemoAccount = {
  email: 'encargado2.demo@institucion.edu',
  fullName: 'Encargado Dos Demo',
  role: 'ENCARGADO',
};

const ISO_INSTANT = /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}(\.\d+)?(Z|[+-]\d{2}:\d{2})$/;
const ISO_DATE = /^\d{4}-\d{2}-\d{2}$/;

interface Problem {
  code: string;
  detail?: string;
  items?: { equipmentId: number; name: string; requested: number; available: number }[];
}

interface LoanBody {
  id: number;
  status: string;
  startDate: string;
  endDate: string;
  effectiveEndDate: string | null;
  requester: string;
  deliveredAt: string | null;
  approvedAt: string | null;
  pickupDeadline: string | null;
  statusHistory: { fromStatus: string | null; toStatus: string; changedBy: string | null }[];
  items: { equipmentId: number; quantity: number }[];
}

interface SummaryBody {
  id: number;
  status: string;
  pickupDeadline: string | null;
  [key: string]: unknown;
}

interface Student extends DemoAccount {
  password: string;
}

interface Context {
  today: string;
  eq: Record<string, ApiEquipment>;
  day: (offset: number) => string;
}

async function setup(request: APIRequestContext, units: Record<string, number>): Promise<Context> {
  const admin = await apiLogin(request, DEMO_ACCOUNTS.admin, seedPassword());
  const categoryId = (await listCategories(request, admin)).find((c) => c.name === 'Audiovisual')?.id as number;
  const today = backendToday(await backendNow(request));
  const eq: Record<string, ApiEquipment> = {};
  for (const [key, total] of Object.entries(units)) {
    eq[key] = await createEquipment(request, admin, {
      inventoryCode: `E2E-${runId}-${key}`.toUpperCase(),
      name: `Equipo ${key} ${tag}`,
      categoryId,
      totalUnits: total,
    });
  }
  return { today, eq, day: (offset) => plusDays(today, offset) };
}

async function newStudent(request: APIRequestContext, label: string): Promise<Student> {
  const email = `e2e.${runId}.${label}@institucion.edu`;
  const response = await request.post('/api/auth/register', { data: { fullName: `Estudiante ${label}`, email, password: PASSWORD } });
  expect(response.status(), await response.text()).toBe(201);
  return { email, fullName: `Estudiante ${label}`, role: 'ESTUDIANTE', password: PASSWORD };
}

/** Solicitud real por la API con un estudiante nuevo (se cierra su sesion de API: el navegador podra iniciar la suya). */
async function requestLoan(request: APIRequestContext, label: string, equipmentId: number, quantity: number, start: string, end: string) {
  const student = await newStudent(request, label);
  const token = await apiLogin(request, student, student.password);
  const response = await request.post('/api/loans', {
    headers: bearer(token),
    data: { startDate: start, endDate: end, items: [{ equipmentId, quantity }] },
  });
  expect(response.status(), await response.text()).toBe(201);
  return { student, loan: (await response.json()) as LoanBody };
}

const managerToken = (request: APIRequestContext): Promise<string> => apiLogin(request, ENCARGADO2, seedPassword());
const adminToken = (request: APIRequestContext): Promise<string> => apiLogin(request, DEMO_ACCOUNTS.admin, seedPassword());

const deliverApi = (request: APIRequestContext, token: string, id: number): Promise<APIResponse> =>
  request.post(`/api/loans/${id}/delivery`, { headers: bearer(token) });

async function getLoan(request: APIRequestContext, token: string, id: number): Promise<LoanBody> {
  const response = await request.get(`/api/loans/${id}`, { headers: bearer(token) });
  expect(response.status()).toBe(200);
  return (await response.json()) as LoanBody;
}

const problem = async (response: APIResponse | { json(): Promise<unknown> }): Promise<Problem> => (await response.json()) as Problem;

/** Inicia sesion en el navegador con el reloj alineado con el del backend (solo la primera vez en la pagina). */
async function loginAs(page: Page, request: APIRequestContext, account: DemoAccount, password: string, align = true): Promise<void> {
  if (align) await installClock(page, await backendNow(request));
  const login = new LoginPage(page);
  await login.goto();
  await login.fill(account.email, password);
  const response = await login.submitAndWaitForResponse();
  expect(response.status()).toBe(200);
  await expect(page).toHaveURL(/\/catalog$/);
}

/** Encargado1 en el navegador -> pantalla "Entregas". */
async function openDeliveries(page: Page, request: APIRequestContext): Promise<DeliveriesPage> {
  await loginAs(page, request, DEMO_ACCOUNTS.encargado1, seedPassword());
  const deliveries = new DeliveriesPage(page);
  await deliveries.open();
  return deliveries;
}

/** "28/12/2026" o "8/1/2026" segun el relleno de ceros que use el navegador. */
const shortDate = (isoDate: string): RegExp => {
  const [y, m, d] = isoDate.split('-');
  return new RegExp(`0?${Number(d)}/0?${Number(m)}/(${y}|${y.slice(2)})\\b`);
};

/** Siembra un APROBADO por SQL con el plazo indicado. */
function seedApproved(equipmentId: number, quantity: number, start: string, end: string, approvedAt: string, pickupDeadline: string): number {
  return insertLoan({ equipmentId, quantity, status: 'APROBADO', start, end, approvedAt, pickupDeadline });
}

// ------------------------------------------------------------------------------------------------ reloj de las 09:00
test.describe('HU-05b Entregar equipos', () => {
  test.skip(!sqlAvailable(), SQL_SKIP_REASON);
  let ctx: Context;

  test.beforeAll(async ({ request }) => {
    ctx = await setup(request, { MAIN: 5, LATE: 3, RET: 5, SHORT: 2, NOSTART: 2, EXPIRED: 2, RACE: 3, STALE: 3, VIEW: 6, MANY: 40, OLD: 1 });
  });

  test('CA1 - Entrega correcta: pasa a ENTREGADO con fecha, hora, encargado y fecha fin efectiva, y el estudiante lo ve @smoke', async ({
    page,
    request,
    evidence,
  }) => {
    const { eq, day, today } = ctx;
    // Flujo real: el estudiante solicita (por la API) y el encargado2 aprueba (por la API) un prestamo que inicia hoy.
    const { student, loan } = await requestLoan(request, 'ca1', eq.MAIN.id, 2, day(0), day(2));
    const manager = await managerToken(request);
    const approval = await request.post(`/api/loans/${loan.id}/approval`, { headers: bearer(manager), data: {} });
    expect(approval.status(), await approval.text()).toBe(200);
    expect(((await approval.json()) as LoanBody).status).toBe('APROBADO');

    const requests: string[] = [];
    page.on('request', (r) => requests.push(`${r.method()} ${new URL(r.url()).pathname}`));
    const deliveries = await openDeliveries(page, request);
    const row = await deliveries.reveal(loan.id);
    await expect(deliveries.title).toHaveText('Entregas');
    await expect(deliveries.requester(loan.id)).toContainText(student.fullName);
    await expect(deliveries.status(loan.id)).toHaveAttribute('data-status', 'APROBADO');
    await expect(deliveries.pickup(loan.id)).toContainText(shortDate(today));
    await expect(deliveries.item(loan.id, eq.MAIN.id)).toContainText(`${eq.MAIN.name} x 2`);
    await evidence('lista-de-aprobados-con-el-prestamo-pendiente');

    await deliveries.deliverButton(loan.id).click();
    await expect(deliveries.prompt(loan.id)).toContainText(`¿Entregar el préstamo #${loan.id} a ${student.fullName}?`);
    await evidence('confirmacion-de-entrega');
    const [response] = await Promise.all([
      page.waitForResponse((r) => r.url().endsWith(`/api/loans/${loan.id}/delivery`) && r.request().method() === 'POST'),
      deliveries.confirm(loan.id).click(),
    ]);
    expect(response.status()).toBe(200);
    // Contrato real: deliveredAt es un instante ISO con desfase de Bogota; effectiveEndDate, una fecha; sin cuerpo en la peticion.
    const body = (await response.json()) as LoanBody;
    expect(response.request().postData() ?? '').toMatch(/^(\{\})?$/);
    expect(body.status).toBe('ENTREGADO');
    expect(body.deliveredAt).toMatch(ISO_INSTANT);
    expect(body.deliveredAt).toMatch(/-05:00$/);
    expect(body.deliveredAt?.slice(0, 10)).toBe(today);
    expect(body.effectiveEndDate).toMatch(ISO_DATE);
    expect(body.effectiveEndDate).toBe(day(2));
    expect(body.statusHistory.at(-1)).toMatchObject({ fromStatus: 'APROBADO', toStatus: 'ENTREGADO', changedBy: 'Encargado Uno Demo' });

    await expect(deliveries.status(loan.id)).toHaveAttribute('data-status', 'ENTREGADO');
    await expect(deliveries.done(loan.id)).toContainText('Préstamo entregado');
    await expect(deliveries.deliveredAt(loan.id)).toContainText(shortDate(today));
    await expect(deliveries.effectiveEnd(loan.id)).toContainText(`Fecha fin efectiva: ${day(2).split('-').reverse().join('/')}`);
    await expect(deliveries.deliverButton(loan.id)).toHaveCount(0);
    await expect(row).toBeVisible();
    await evidence('entregado-con-fecha-y-fecha-fin-efectiva');
    // El plazo viene en el resumen: la fila no pide el detalle del prestamo (GET /api/loans/{id}).
    expect(requests.filter((r) => /^GET \/api\/loans\/\d+$/.test(r))).toEqual([]);

    const saved = await getLoan(request, manager, loan.id);
    expect(saved).toMatchObject({ status: 'ENTREGADO', effectiveEndDate: day(2) });
    expect(saved.deliveredAt).toBe(body.deliveredAt);

    // Tras recargar, ya no aparece entre los pendientes de entrega.
    await deliveries.refresh();
    await expect(deliveries.row(loan.id)).toHaveCount(0);
    await evidence('ya-no-aparece-entre-los-aprobados');

    // El estudiante lo ve ENTREGADO con su "Fecha fin" en Mis solicitudes.
    await new AppShell(page).logout();
    await loginAs(page, request, student, student.password, false);
    const mine = new MyRequestsPage(page);
    await mine.open();
    await expect(mine.statusChip(loan.id)).toHaveAttribute('data-status', 'ENTREGADO');
    await expect(page.getByTestId(`loan-end-date-${loan.id}`)).toContainText('Fecha fin');
    await expect(page.getByTestId(`loan-end-date-${loan.id}`)).toContainText(shortDate(day(2)));
    await evidence('el-estudiante-lo-ve-entregado-con-fecha-fin');
  });

  test('CA2 - Préstamo no aprobado: "Solo se entregan préstamos aprobados", el estado no cambia y no se lista para entregar', async ({
    page,
    request,
    evidence,
  }) => {
    const { eq, day } = ctx;
    const { loan } = await requestLoan(request, 'ca2', eq.MAIN.id, 1, day(1), day(1));
    expect(loan.status).toBe('SOLICITADO');
    const manager = await managerToken(request);
    const response = await deliverApi(request, manager, loan.id);
    expect(response.status()).toBe(409);
    expect(await problem(response)).toMatchObject({ code: 'LOAN_NOT_APPROVED', detail: 'Solo se entregan préstamos aprobados' });
    expect((await getLoan(request, manager, loan.id)).status).toBe('SOLICITADO');

    // La pantalla solo lista APROBADOS: la solicitud pendiente no ofrece el boton Entregar.
    const deliveries = await openDeliveries(page, request);
    await expect(deliveries.page).toBeVisible();
    await expect(deliveries.row(loan.id)).toHaveCount(0);
    await expect(deliveries.deliverButton(loan.id)).toHaveCount(0);
    await evidence('solicitado-no-se-ofrece-para-entregar-y-la-api-lo-rechaza');
  });

  test('CA3 - Entrega antes del inicio: "El préstamo aún no inicia" y el préstamo sigue APROBADO', async ({ page, request, evidence }) => {
    const { eq, day, today } = ctx;
    const id = seedApproved(eq.NOSTART.id, 1, day(5), day(7), `${today} 08:30:00`, `${day(5)} 10:00:00`);
    const deliveries = await openDeliveries(page, request);
    await deliveries.reveal(id);
    await expect(deliveries.pickup(id)).toContainText(shortDate(day(5)));
    await evidence('aprobado-con-inicio-futuro');

    const response = await deliveries.deliver(id);
    expect(response.status()).toBe(409);
    expect(await problem(response)).toMatchObject({ code: 'LOAN_NOT_STARTED', detail: 'El préstamo aún no inicia' });
    await expect(deliveries.error(id)).toContainText('El préstamo aún no inicia');
    await expect(deliveries.status(id)).toHaveAttribute('data-status', 'APROBADO');
    // Tras el error se mantiene la confirmacion: el encargado puede reintentar o cancelar.
    await expect(deliveries.confirm(id)).toBeVisible();
    await evidence('mensaje-el-prestamo-aun-no-inicia');
    expect((await getLoan(request, await managerToken(request), id)).status).toBe('APROBADO');
  });

  test('CA5 - Plazo de recogida vencido: "Solo se entregan préstamos aprobados"; un NO_RECOGIDO ya cerrado tampoco se entrega', async ({
    page,
    request,
    evidence,
  }) => {
    const { eq, day } = ctx;
    // APROBADO cuyo plazo ya paso (el cierre automatico aun no lo ha movido): la API lo trata como cerrado (A-12).
    const expired = seedApproved(eq.EXPIRED.id, 1, day(-1), day(1), `${day(-2)} 10:00:00`, `${day(-1)} 10:00:00`);
    // Ya cerrado como RECHAZADO "No recogido" (Escenario 5).
    const closed = insertLoan({ equipmentId: eq.EXPIRED.id, quantity: 1, status: 'NO_RECOGIDO', start: day(-1), end: day(1) });
    const deliveries = await openDeliveries(page, request);
    await deliveries.reveal(expired);
    await evidence('aprobado-con-plazo-vencido-aun-en-la-lista');

    const response = await deliveries.deliver(expired);
    expect(response.status()).toBe(409);
    expect(await problem(response)).toMatchObject({ code: 'LOAN_NOT_APPROVED', detail: 'Solo se entregan préstamos aprobados' });
    await expect(deliveries.error(expired)).toContainText('Solo se entregan préstamos aprobados');
    await expect(deliveries.refreshRow(expired)).toBeVisible();
    await expect(deliveries.status(expired)).toHaveAttribute('data-status', 'APROBADO');
    await evidence('plazo-vencido-no-se-puede-entregar');
    const manager = await managerToken(request);
    expect((await getLoan(request, manager, expired)).status).toBe('APROBADO');

    // El RECHAZADO "No recogido" no se lista y la API responde lo mismo sin cambiar el estado.
    await expect(deliveries.row(closed)).toHaveCount(0);
    const direct = await deliverApi(request, manager, closed);
    expect(direct.status()).toBe(409);
    expect(await problem(direct)).toMatchObject({ code: 'LOAN_NOT_APPROVED', detail: 'Solo se entregan préstamos aprobados' });
    const after = await getLoan(request, manager, closed);
    expect(after.status).toBe('RECHAZADO');
    await evidence('no-recogido-cerrado-no-se-entrega');
  });

  test('CA6 - ESTUDIANTE sin acceso: la pantalla lleva a "Acceso denegado", no hay enlace y la API responde 403', async ({
    page,
    request,
    evidence,
  }) => {
    const { eq, day } = ctx;
    const apiStudent = await newStudent(request, 'ca6api');
    const apiToken = await apiLogin(request, apiStudent, apiStudent.password);
    const { loan } = await requestLoan(request, 'ca6own', eq.MAIN.id, 1, day(1), day(1));
    const forbidden = await deliverApi(request, apiToken, loan.id);
    expect(forbidden.status()).toBe(403);
    expect(await problem(forbidden)).toMatchObject({ code: 'ACCESS_DENIED', detail: 'Acceso denegado' });

    const student = await newStudent(request, 'ca6web');
    await loginAs(page, request, student, student.password);
    const shell = new AppShell(page);
    const deliveries = new DeliveriesPage(page);
    await expect(shell.userRole).toHaveText('ESTUDIANTE');
    await expect(deliveries.navLink()).toHaveCount(0);
    await evidence('estudiante-sin-enlace-de-entregas');
    await page.goto('/loans/deliveries');
    await expect(page).toHaveURL(/\/access-denied$/);
    await expect(shell.accessDeniedMessage).toHaveText('Acceso denegado');
    await expect(deliveries.page).toHaveCount(0);
    await evidence('estudiante-acceso-denegado-a-la-pantalla');
  });

  test('CA7 - Unidades retenidas: tras la entrega la disponibilidad del rango sigue en 3 de 5', async ({ page, request, evidence }) => {
    const { eq, day, today } = ctx;
    const manager = await managerToken(request);
    const availability = async (): Promise<number | undefined> => {
      const response = await request.get(`/api/equipment?from=${today}&to=${day(2)}&q=${encodeURIComponent(eq.RET.name)}`, { headers: bearer(manager) });
      const found = ((await response.json()) as { content: { id: number; availableUnits: number }[] }).content;
      return found.find((e) => e.id === eq.RET.id)?.availableUnits;
    };
    const id = seedApproved(eq.RET.id, 2, today, day(2), `${day(-1)} 10:00:00`, `${today} 17:00:00`);
    expect(await availability()).toBe(3);

    const deliveries = await openDeliveries(page, request);
    await deliveries.reveal(id);
    await evidence('aprobado-de-2-unidades-sobre-un-total-de-5');
    const response = await deliveries.deliver(id);
    expect(response.status()).toBe(200);
    await expect(deliveries.status(id)).toHaveAttribute('data-status', 'ENTREGADO');
    expect(await availability()).toBe(3);
    expect((await getLoan(request, manager, id)).status).toBe('ENTREGADO');
    await evidence('entregado-y-la-disponibilidad-sigue-en-3');
  });

  test('CA8 - Entrega tardía (plazo cruzado a otro día): la fecha fin efectiva es el día de la entrega', async ({ page, request, evidence }) => {
    const { eq, day, today } = ctx;
    // Prestamo de 1 dia que vencio ayer, aprobado ayer a las 5:00 PM (plazo hasta las 10:00 AM de hoy; aqui se amplia a las 5:00 PM de hoy).
    const id = seedApproved(eq.LATE.id, 1, day(-1), day(-1), `${day(-1)} 17:00:00`, `${today} 17:00:00`);
    const deliveries = await openDeliveries(page, request);
    await deliveries.reveal(id);
    await expect(deliveries.dates(id)).toContainText(shortDate(day(-1)));
    await evidence('aprobado-cuya-fecha-fin-ya-paso');

    const response = await deliveries.deliver(id);
    expect(response.status()).toBe(200);
    const body = (await response.json()) as LoanBody;
    expect(body.status).toBe('ENTREGADO');
    expect(body.endDate).toBe(day(-1));
    expect(body.effectiveEndDate).toBe(today);
    expect(body.deliveredAt).toMatch(ISO_INSTANT);
    await expect(deliveries.effectiveEnd(id)).toContainText(`Fecha fin efectiva: ${today.split('-').reverse().join('/')}`);
    await expect(deliveries.status(id)).toHaveAttribute('data-status', 'ENTREGADO');
    await evidence('fecha-fin-efectiva-igual-al-dia-de-la-entrega');
    const saved = await getLoan(request, await managerToken(request), id);
    expect(saved).toMatchObject({ status: 'ENTREGADO', endDate: day(-1), effectiveEndDate: today });
  });

  test('CA9 - Total del equipo que no cubre la cantidad: "Unidades insuficientes" con el detalle y el préstamo sigue APROBADO', async ({
    page,
    request,
    evidence,
  }) => {
    const { eq, day, today } = ctx;
    const id = seedApproved(eq.SHORT.id, 2, today, day(1), `${day(-1)} 10:00:00`, `${today} 17:00:00`);
    setTotalUnits(eq.SHORT.id, 1); // devolucion con unidades PERDIDO (HU-05d) simulada
    const deliveries = await openDeliveries(page, request);
    await deliveries.reveal(id);
    const response = await deliveries.deliver(id);
    expect(response.status()).toBe(409);
    const body = await problem(response);
    expect(body).toMatchObject({ code: 'INSUFFICIENT_UNITS' });
    expect(body.items?.[0]).toMatchObject({ equipmentId: eq.SHORT.id, requested: 2, available: 1 });
    await expect(deliveries.error(id)).toContainText('Unidades insuficientes');
    await expect(deliveries.shortages(id)).toContainText(`${eq.SHORT.name}: pide 2 y hay 1 disponibles`);
    await expect(deliveries.status(id)).toHaveAttribute('data-status', 'APROBADO');
    await evidence('unidades-insuficientes-con-detalle-por-equipo');
    expect((await getLoan(request, await managerToken(request), id)).status).toBe('APROBADO');
  });

  test('CA10 - Doble entrega concurrente: una gana (200) y la otra recibe 409 y el préstamo queda ENTREGADO una sola vez', async ({
    page,
    request,
    evidence,
  }) => {
    const { eq, day, today } = ctx;
    const id = seedApproved(eq.RACE.id, 1, today, day(1), `${day(-1)} 10:00:00`, `${today} 17:00:00`);
    const [manager, admin] = await Promise.all([managerToken(request), adminToken(request)]);
    const results = await Promise.all([deliverApi(request, manager, id), deliverApi(request, admin, id)]);
    const statuses = results.map((r) => r.status()).sort();
    expect(statuses).toEqual([200, 409]);
    const loser = results.find((r) => r.status() === 409) as APIResponse;
    expect(['LOAN_NOT_APPROVED', 'CONCURRENT_MODIFICATION']).toContain((await problem(loser)).code);
    const saved = await getLoan(request, await adminToken(request), id);
    expect(saved.status).toBe('ENTREGADO');
    expect(saved.statusHistory.filter((h) => h.toStatus === 'ENTREGADO')).toHaveLength(1);

    // La pantalla del encargado ya no lo ofrece: una sola entrega quedo registrada.
    const deliveries = await openDeliveries(page, request);
    await expect(deliveries.page).toBeVisible();
    await expect(deliveries.row(id)).toHaveCount(0);
    await evidence('tras-la-carrera-el-prestamo-ya-no-esta-pendiente-de-entrega');
  });

  test('CA11 - Lista desactualizada: si otro encargado ya entregó, la pantalla avisa y permite actualizar la lista', async ({
    page,
    request,
    evidence,
  }) => {
    const { eq, day, today } = ctx;
    const id = seedApproved(eq.STALE.id, 1, today, day(1), `${day(-1)} 10:00:00`, `${today} 17:00:00`);
    const deliveries = await openDeliveries(page, request);
    await deliveries.reveal(id);
    await evidence('encargado-1-ve-el-aprobado');
    // El encargado2 entrega primero por la API; la pantalla del encargado1 sigue mostrando el APROBADO.
    expect((await deliverApi(request, await managerToken(request), id)).status()).toBe(200);
    const response = await deliveries.deliver(id);
    expect(response.status()).toBe(409);
    expect((await problem(response)).code).toBe('LOAN_NOT_APPROVED');
    await expect(deliveries.error(id)).toContainText('Solo se entregan préstamos aprobados');
    await evidence('segunda-entrega-rechazada-con-aviso');
    await deliveries.refreshRow(id).click();
    await expect(deliveries.row(id)).toHaveCount(0);
    await evidence('lista-actualizada-sin-el-prestamo-entregado');
  });

  test('CA12 - Contrato: el resumen del listado trae pickupDeadline y el listado de entregas no pide el detalle por fila', async ({
    page,
    request,
    evidence,
  }) => {
    const { eq, day, today } = ctx;
    const id = seedApproved(eq.VIEW.id, 1, today, day(1), `${day(-1)} 10:00:00`, `${today} 17:00:00`);
    const detailCalls: string[] = [];
    page.on('request', (r) => {
      if (/\/api\/loans\/\d+$/.test(new URL(r.url()).pathname) && r.method() === 'GET') detailCalls.push(r.url());
    });
    await loginAs(page, request, DEMO_ACCOUNTS.encargado1, seedPassword());
    const deliveries = new DeliveriesPage(page);
    const [list] = await Promise.all([page.waitForResponse((r) => new URL(r.url()).pathname === '/api/loans' && r.request().method() === 'GET'), deliveries.navLink().click()]);
    const url = new URL(list.url());
    expect(url.searchParams.get('status')).toBe('APROBADO');
    const content = ((await list.json()) as { content: SummaryBody[] }).content;
    expect(content.length).toBeGreaterThan(0);
    for (const loan of content) {
      expect(loan.status).toBe('APROBADO');
      expect(loan.pickupDeadline).toMatch(ISO_INSTANT);
    }
    await deliveries.loading.waitFor({ state: 'detached' });
    await deliveries.reveal(id);
    await expect(deliveries.pickup(id)).toContainText(shortDate(today));
    await expect(deliveries.pickup(id)).not.toContainText('No disponible');
    expect(detailCalls).toEqual([]);
    await evidence('plazo-de-recogida-desde-el-resumen-sin-llamadas-de-detalle');
  });

  test('CA13 - Responsive: tabla desde 768 px y tarjetas apiladas por debajo, sin scroll horizontal', async ({ page, request, evidence }) => {
    const { eq, day, today } = ctx;
    const id = seedApproved(eq.VIEW.id, 1, today, day(1), `${day(-1)} 10:00:00`, `${today} 17:00:00`);
    await page.setViewportSize({ width: 1024, height: 768 });
    const deliveries = await openDeliveries(page, request);
    await deliveries.reveal(id);
    for (const width of [1440, 1024, 768]) {
      await page.setViewportSize({ width, height: 900 });
      await expect(deliveries.table.locator('thead')).toBeVisible();
      await expect(deliveries.table.getByRole('columnheader', { name: 'Plazo de recogida' })).toBeVisible();
      await expectNoHorizontalScroll(page);
      await expect(deliveries.deliverButton(id)).toBeVisible();
      await evidence(`tabla-a-${width}-px`);
    }
    for (const width of [767, 360]) {
      await page.setViewportSize({ width, height: 800 });
      // El encabezado queda solo para lectores de pantalla (1x1 px recortado) y cada fila es una tarjeta apilada.
      const head = await deliveries.table.locator('thead').boundingBox();
      expect(head?.width, `ancho del thead a ${width}px`).toBeLessThanOrEqual(1);
      expect(await deliveries.row(id).evaluate((el) => getComputedStyle(el).display), `display de la fila a ${width}px`).toBe('block');
      await expect(deliveries.row(id)).toBeVisible();
      await expect(deliveries.pickup(id)).toBeVisible();
      await expect(deliveries.pickup(id)).toHaveAttribute('data-label', 'Plazo de recogida');
      await expect(deliveries.deliverButton(id)).toBeVisible();
      await expectNoHorizontalScroll(page);
      await evidence(`tarjetas-a-${width}-px`);
    }
  });

  test('CA14 - Paginación: más de 20 aprobados se reparten en páginas de 20 y se navega entre ellas', async ({ page, request, evidence }) => {
    const { eq, day, today } = ctx;
    // 21 aprobados con inicio lejano (al final del orden por fecha de inicio): garantizan al menos dos paginas.
    const far = day(300);
    for (let i = 0; i < 21; i++) seedApproved(eq.MANY.id, 1, far, far, `${today} 08:00:00`, `${far} 10:00:00`);
    const deliveries = await openDeliveries(page, request);
    await expect(deliveries.pager).toBeVisible();
    await expect(deliveries.pageInfo).toContainText('Página 1 de');
    await expect(deliveries.previous).toBeDisabled();
    await expect(deliveries.list.locator('tr')).toHaveCount(20);
    const total = Number((await deliveries.total.innerText()).match(/\d+/)?.[0]);
    expect(total).toBeGreaterThan(20);
    await evidence('primera-pagina-con-20-filas');
    await deliveries.goNext();
    await expect(deliveries.pageInfo).toContainText('Página 2 de');
    await expect(deliveries.previous).toBeEnabled();
    expect(await deliveries.list.locator('tr').count()).toBe(Math.min(20, total - 20));
    await evidence('segunda-pagina');
  });

  test('CA15 - Diseño y accesibilidad: tabla con encabezados y nombre accesible, un único h1 y botón Entregar con nombre propio', async ({
    page,
    request,
    evidence,
  }) => {
    const { eq, day, today } = ctx;
    const id = seedApproved(eq.OLD.id, 1, today, day(1), `${day(-1)} 10:00:00`, `${today} 17:00:00`);
    await page.setViewportSize({ width: 1024, height: 768 });
    const deliveries = await openDeliveries(page, request);
    await deliveries.reveal(id);
    await expect(page.getByRole('heading', { level: 1 })).toHaveCount(1);
    await expect(deliveries.table).toHaveAttribute('aria-label', 'Préstamos aprobados por entregar');
    await expect(deliveries.table.getByRole('columnheader')).toHaveText(['Solicitante', 'Fechas', 'Equipos', 'Plazo de recogida', 'Estado', 'Acciones']);
    await expect(page.getByRole('button', { name: `Entregar el préstamo ${id}` })).toBeVisible();
    await expect(page).toHaveTitle(/Entregas/);
    await evidence('tabla-accesible-con-encabezados');
  });
});

// ------------------------------------------------------------------------------------------ reloj de las 17:01 (fuera de horario)
test.describe('HU-05b Entrega fuera del horario de servicio (después de las 5:00 PM)', () => {
  test.skip(!NOCHE_URL, 'Requiere E2E_BASE_URL_NOCHE: copia del stack con reloj fijo de arranque a las 17:01 (prestalab.clock.fixed-start).');
  test.skip(!sqlAvailable(), SQL_SKIP_REASON);
  test.use({ baseURL: NOCHE_URL });
  let ctx: Context;

  test.beforeAll(async ({ request }) => {
    ctx = await setup(request, { NIGHT: 3 });
  });

  test('CA4 - A las 5:01 PM entregar se bloquea con "El servicio inicia a las 8:00 AM" (texto provisional P-E2-4) aunque el plazo siga abierto', async ({
    page,
    request,
    evidence,
  }) => {
    const { eq, day, today } = ctx;
    const now = await backendNow(request);
    const seconds = Number(now.slice(11, 13)) * 3600 + Number(now.slice(14, 16)) * 60;
    test.skip(seconds < 17 * 3600 + 60 || seconds >= 23.9 * 3600, 'El reloj nocturno salió de la ventana 17:01-23:54: reinicie api-noche.');
    // Inicia hoy y se aprobo a las 4:00 PM: plazo hasta las 9:00 AM de manana, todavia abierto a las 5:01 PM.
    const id = seedApproved(eq.NIGHT.id, 1, today, day(1), `${today} 16:00:00`, `${day(1)} 09:00:00`);
    const deliveries = await openDeliveries(page, request);
    await deliveries.reveal(id);
    await expect(deliveries.pickup(id)).toContainText(shortDate(day(1)));
    await evidence('aprobado-con-plazo-abierto-a-las-5-01-pm');

    const response = await deliveries.deliver(id);
    expect(response.status()).toBe(409);
    expect(await problem(response)).toMatchObject({ code: 'SERVICE_NOT_STARTED', detail: 'El servicio inicia a las 8:00 AM' });
    await expect(deliveries.error(id)).toHaveText('El servicio inicia a las 8:00 AM');
    await expect(deliveries.status(id)).toHaveAttribute('data-status', 'APROBADO');
    await evidence('mensaje-el-servicio-inicia-a-las-8-00-am');
    expect((await getLoan(request, await managerToken(request), id)).status).toBe('APROBADO');
  });
});
