import { type APIRequestContext, type APIResponse, type Page, type Response } from '@playwright/test';

import { test, expect } from '../support/evidence';
import { DEMO_ACCOUNTS, seedPassword, type DemoAccount } from '../support/accounts';
import { apiLogin, bearer, createEquipment, listCategories, type ApiEquipment } from '../support/api';
import { backendNow, backendToday, installClock } from '../support/clock';
import { SQL_SKIP_REASON, insertLoan, plusDays, sqlAvailable } from '../support/sql';
import { AppShell } from '../pages/app-shell.page';
import { InboxPage } from '../pages/inbox.page';
import { LoginPage } from '../pages/login.page';
import { MyRequestsPage } from '../pages/my-requests.page';

test.use({ funcionalidad: 'aprobar-solicitud' });

// HU-05a (PLAB-17, PLAB-67/68, PLAB-69). Cada ejecucion crea sus equipos E2E-<marca>-... (ADMIN, por la API) y un estudiante
// nuevo por solicitud (registro por la API). Nada se borra (A-7). Las sesiones son unicas por cuenta: el navegador usa
// encargado1; la API usa encargado2 y el ADMIN, para que una sesion no desplace a la otra. Las fechas salen del reloj del
// BACKEND (perfil e2e: arranca a las 09:00 de hoy en Bogota). Cada prueba usa un dia de inicio propio para aislar su bandeja.
//
// Casos tardios: el reloj del backend avanza desde su arranque, asi que los escenarios de "despues de las 3:00 PM"
// (E2E_BASE_URL_TARDE, reloj 15:02) y "5:01 PM" (E2E_BASE_URL_NOCHE, reloj 17:01) corren contra dos copias del stack
// con otro reloj fijo de arranque (prestalab.clock.fixed-start, perfil e2e). Sin esas URLs se omiten con motivo.
const runId = Date.now().toString(36);
const tag = `e2e-${runId}`;
const PASSWORD = 'Clave2024';
const TARDE_URL = process.env.E2E_BASE_URL_TARDE;
const NOCHE_URL = process.env.E2E_BASE_URL_NOCHE;

const ENCARGADO2: DemoAccount = {
  email: 'encargado2.demo@institucion.edu',
  fullName: 'Encargado Dos Demo',
  role: 'ENCARGADO',
};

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
  requester: string;
  closureNote: string | null;
  approvedAt: string | null;
  pickupDeadline: string | null;
  statusHistory: { fromStatus: string | null; toStatus: string; changedBy: string | null }[];
  items: { equipmentId: number; quantity: number }[];
}

interface Student extends DemoAccount {
  password: string;
}

interface Context {
  adminToken: string;
  categoryId: number;
  today: string;
  eq: Record<string, ApiEquipment>;
  /** Hoy (reloj del backend) más `offset` días. */
  day: (offset: number) => string;
  /** Día lejano propio de esta ejecución: aísla la bandeja de cada prueba aunque se repita la corrida sobre la misma base. */
  far: (offset: number) => string;
}

async function setup(request: APIRequestContext, units: Record<string, number>): Promise<Context> {
  const adminToken = await apiLogin(request, DEMO_ACCOUNTS.admin, seedPassword());
  const categoryId = (await listCategories(request, adminToken)).find((c) => c.name === 'Audiovisual')?.id as number;
  const today = backendToday(await backendNow(request));
  const eq: Record<string, ApiEquipment> = {};
  for (const [key, total] of Object.entries(units)) {
    eq[key] = await createEquipment(request, adminToken, {
      inventoryCode: `E2E-${runId}-${key}`.toUpperCase(),
      name: `Equipo ${key} ${tag}`,
      categoryId,
      totalUnits: total,
    });
  }
  // Bloque de 90 días propio de cada minuto de ejecución (cíclico cada 400 minutos): dos corridas sobre la misma base no se pisan.
  const shift = 10 + 90 * (Math.floor(Date.now() / 60_000) % 400);
  return { adminToken, categoryId, today, eq, day: (offset) => plusDays(today, offset), far: (offset) => plusDays(today, shift + offset) };
}

async function newStudent(request: APIRequestContext, label: string): Promise<Student> {
  const email = `e2e.${runId}.${label}@institucion.edu`;
  const response = await request.post('/api/auth/register', {
    data: { fullName: `Estudiante ${label}`, email, password: PASSWORD },
  });
  expect(response.status(), await response.text()).toBe(201);
  return { email, fullName: `Estudiante ${label}`, role: 'ESTUDIANTE', password: PASSWORD };
}

/** Crea una solicitud SOLICITADO con un estudiante nuevo (un titular por solicitud: sin tropezar con el limite de 3). */
async function requestLoan(
  request: APIRequestContext,
  label: string,
  equipmentId: number,
  quantity: number,
  start: string,
  end: string,
): Promise<{ student: Student; loan: LoanBody }> {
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

const approveApi = (request: APIRequestContext, token: string, id: number, body: object | null = {}): Promise<APIResponse> =>
  request.post(`/api/loans/${id}/approval`, { headers: bearer(token), ...(body === null ? {} : { data: body }) });

const rejectApi = (request: APIRequestContext, token: string, id: number, reason: string): Promise<APIResponse> =>
  request.post(`/api/loans/${id}/rejection`, { headers: bearer(token), data: { reason } });

async function getLoan(request: APIRequestContext, token: string, id: number): Promise<LoanBody> {
  const response = await request.get(`/api/loans/${id}`, { headers: bearer(token) });
  expect(response.status()).toBe(200);
  return (await response.json()) as LoanBody;
}

const problem = async (response: APIResponse | Response): Promise<Problem> => (await response.json()) as Problem;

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

/** Encargado1 en el navegador -> bandeja filtrada por un solo dia de inicio. */
async function openInbox(page: Page, request: APIRequestContext, day: string, to = day): Promise<InboxPage> {
  await loginAs(page, request, DEMO_ACCOUNTS.encargado1, seedPassword());
  const inbox = new InboxPage(page);
  await inbox.open();
  await inbox.filter({ from: day, to });
  return inbox;
}

/** "10:00 a. m." con espacios normales o estrechos que produce el ICU del navegador. */
const clockText = (hour: number, minute = 0, ampm: 'a' | 'p' = 'a'): RegExp =>
  new RegExp(`\\b${hour}:${String(minute).padStart(2, '0')}\\s*${ampm}\\.\\s*m\\.`);

const shortDate = (isoDate: string): string =>
  new Intl.DateTimeFormat('es-CO', { timeZone: 'America/Bogota', dateStyle: 'short' }).format(new Date(`${isoDate}T12:00:00-05:00`));

const secondsOfDay = (iso: string): number => {
  const m = /T(\d{2}):(\d{2}):(\d{2})/.exec(iso);
  return Number(m?.[1]) * 3600 + Number(m?.[2]) * 60 + Number(m?.[3]);
};

// ------------------------------------------------------------------------------------------------ reloj de las 09:00
test.describe('HU-05a Aprobar o rechazar solicitudes', () => {
  let ctx: Context;

  test.beforeAll(async ({ request }) => {
    ctx = await setup(request, { A3: 3, ONE: 1, THREE: 3, LAST: 1, RACE: 1, MAINT: 5, MANY: 60, SPAN: 1, WIDE: 10 });
  });

  test('CA1 - Aprobar: pasa a APROBADO con quien y cuándo, muestra el plazo de recogida y baja la disponibilidad @smoke', async ({
    page,
    request,
    evidence,
  }) => {
    const { far, eq } = ctx;
    const { loan, student } = await requestLoan(request, 'ca1', eq.A3.id, 2, far(20), far(21));
    expect(loan.status).toBe('SOLICITADO');

    const inbox = await openInbox(page, request, far(20));
    await expect(inbox.card(loan.id)).toBeVisible();
    await expect(inbox.requester(loan.id)).toContainText(student.fullName);
    await expect(inbox.statusChip(loan.id)).toHaveAttribute('data-status', 'SOLICITADO');
    await evidence('bandeja-con-la-solicitud-pendiente');

    await inbox.approveButton(loan.id).click();
    await expect(inbox.approvePrompt(loan.id)).toContainText(`¿Aprobar la solicitud #${loan.id}`);
    await evidence('confirmacion-de-aprobacion');
    const [response] = await Promise.all([
      page.waitForResponse((r) => r.url().endsWith(`/api/loans/${loan.id}/approval`) && r.request().method() === 'POST'),
      inbox.approveConfirm(loan.id).click(),
    ]);
    // Contrato: el frontend envía POST /approval con cuerpo `{}` y el backend lo acepta.
    expect(response.request().postData()).toBe('{}');
    expect(response.status()).toBe(200);
    const body = (await response.json()) as LoanBody;
    expect(body.status).toBe('APROBADO');
    // Se aprueba antes del día de inicio: el plazo cuenta desde las 8:00 AM del día de inicio, hasta las 10:00 AM.
    expect(body.pickupDeadline).toBe(`${far(20)}T10:00:00-05:00`);

    await expect(inbox.statusChip(loan.id)).toHaveAttribute('data-status', 'APROBADO');
    await expect(inbox.approved(loan.id)).toContainText('Solicitud aprobada');
    await expect(inbox.approver(loan.id)).toContainText('Aprobada por Encargado Uno Demo');
    await expect(inbox.pickup(loan.id)).toContainText(shortDate(far(20)).replace(/^0/, ''));
    await expect(inbox.pickup(loan.id)).toContainText(clockText(10));
    await evidence('aprobada-con-plazo-de-recogida-10-am');

    const manager = await managerToken(request);
    const saved = await getLoan(request, manager, loan.id);
    expect(saved.status).toBe('APROBADO');
    expect(saved.approvedAt).not.toBeNull();
    expect(saved.statusHistory.at(-1)).toMatchObject({ fromStatus: 'SOLICITADO', toStatus: 'APROBADO', changedBy: 'Encargado Uno Demo' });
    const availability = await request.get(`/api/equipment?from=${far(20)}&to=${far(21)}&q=${encodeURIComponent(eq.A3.name)}`, {
      headers: bearer(manager),
    });
    const found = ((await availability.json()) as { content: { id: number; availableUnits: number }[] }).content;
    expect(found.find((e) => e.id === eq.A3.id)?.availableUnits).toBe(1);
    await evidence('disponibilidad-del-rango-baja-de-3-a-1');

    await inbox.refresh.click();
    await expect(inbox.empty).toBeVisible();
    await expect(inbox.card(loan.id)).toHaveCount(0);
    await evidence('ya-no-aparece-entre-las-pendientes');
  });

  test('CA2 - Rechazar con motivo válido: pasa a RECHAZADO y el estudiante ve el motivo', async ({ page, request, evidence }) => {
    const { far, eq } = ctx;
    const reason = 'Equipo reservado para examen';
    const { loan, student } = await requestLoan(request, 'ca2', eq.A3.id, 1, far(22), far(22));
    const inbox = await openInbox(page, request, far(22));
    await expect(inbox.card(loan.id)).toBeVisible();

    await inbox.openReject(loan.id, reason);
    await evidence('formulario-de-rechazo-con-motivo');
    const [response] = await Promise.all([
      page.waitForResponse((r) => r.url().endsWith(`/api/loans/${loan.id}/rejection`) && r.request().method() === 'POST'),
      inbox.rejectConfirm(loan.id).click(),
    ]);
    expect(response.request().postDataJSON()).toEqual({ reason });
    expect(response.status()).toBe(200);
    await expect(inbox.statusChip(loan.id)).toHaveAttribute('data-status', 'RECHAZADO');
    await expect(inbox.rejected(loan.id)).toContainText(`Motivo: ${reason}`);
    await evidence('solicitud-rechazada-con-motivo');

    const saved = await getLoan(request, await managerToken(request), loan.id);
    expect(saved).toMatchObject({ status: 'RECHAZADO', closureNote: reason });

    // El estudiante lo ve en "Mis solicitudes" (RN-04.7).
    await new AppShell(page).logout();
    await loginAsStudentSameClock(page, student);
    const mine = new MyRequestsPage(page);
    await mine.open();
    await expect(mine.statusChip(loan.id)).toHaveAttribute('data-status', 'RECHAZADO');
    await expect(mine.reason(loan.id)).toContainText(reason);
    await evidence('el-estudiante-ve-el-motivo-del-rechazo');
  });

  test('CA3 - Motivo con menos de 10 o más de 250 caracteres muestra el mensaje y la solicitud sigue SOLICITADO', async ({
    page,
    request,
    evidence,
  }) => {
    const { far, eq } = ctx;
    const { loan } = await requestLoan(request, 'ca3', eq.A3.id, 1, far(23), far(23));
    const inbox = await openInbox(page, request, far(23));
    const posts: string[] = [];
    page.on('request', (r) => {
      if (r.method() === 'POST' && r.url().endsWith('/rejection')) posts.push(r.url());
    });

    await inbox.openReject(loan.id, 'No');
    await inbox.rejectConfirm(loan.id).click();
    await expect(inbox.reasonError(loan.id)).toHaveText('El motivo debe tener entre 10 y 250 caracteres');
    await expect(inbox.statusChip(loan.id)).toHaveAttribute('data-status', 'SOLICITADO');
    await evidence('motivo-no-menor-a-10-caracteres');

    await inbox.reasonInput(loan.id).fill('x'.repeat(251));
    await inbox.rejectConfirm(loan.id).click();
    await expect(inbox.reasonError(loan.id)).toHaveText('El motivo debe tener entre 10 y 250 caracteres');
    await evidence('motivo-de-251-caracteres');
    expect(posts).toHaveLength(0);
    expect((await getLoan(request, await managerToken(request), loan.id)).status).toBe('SOLICITADO');

    // El servidor aplica la misma regla (400 por campo) y respeta los límites 10 y 250 (sin contar espacios de los extremos).
    const token = await managerToken(request);
    for (const bad of ['123456789', 'x'.repeat(251), '   abc   ', '']) {
      const res = await rejectApi(request, token, loan.id, bad);
      expect(res.status(), `motivo "${bad.slice(0, 12)}"`).toBe(400);
      const body = await problem(res);
      expect(body.code).toBe('VALIDATION_ERROR');
      expect(body.errors).toEqual([{ field: 'reason', message: 'El motivo debe tener entre 10 y 250 caracteres' }]);
    }
    expect((await getLoan(request, token, loan.id)).status).toBe('SOLICITADO');
    const min = await requestLoan(request, 'ca3min', ctx.eq.A3.id, 1, far(23), far(23));
    const max = await requestLoan(request, 'ca3max', ctx.eq.A3.id, 1, far(23), far(23));
    expect((await rejectApi(request, token, min.loan.id, 'x'.repeat(10))).status()).toBe(200);
    expect((await rejectApi(request, token, max.loan.id, 'x'.repeat(250))).status()).toBe(200);
  });

  test('CA4 - Competencia por la última unidad: con A aprobada, aprobar B se bloquea con "Unidades insuficientes"', async ({
    page,
    request,
    evidence,
  }) => {
    const { far, eq } = ctx;
    const a = await requestLoan(request, 'ca4a', eq.ONE.id, 1, far(24), far(25));
    const b = await requestLoan(request, 'ca4b', eq.ONE.id, 1, far(24), far(25));
    const manager = await managerToken(request);
    expect((await approveApi(request, manager, a.loan.id)).status()).toBe(200);

    const inbox = await openInbox(page, request, far(24));
    await expect(inbox.card(b.loan.id)).toBeVisible();
    await expect(inbox.card(a.loan.id)).toHaveCount(0);
    await evidence('b-pendiente-con-a-ya-aprobada');

    const response = await inbox.approve(b.loan.id);
    expect(response.status()).toBe(409);
    expect((await problem(response)).code).toBe('INSUFFICIENT_UNITS');
    await expect(inbox.cardError(b.loan.id)).toContainText('Unidades insuficientes');
    await expect(inbox.shortages(b.loan.id)).toContainText(`${eq.ONE.name}: pide 1 y hay 0 disponibles`);
    await expect(inbox.statusChip(b.loan.id)).toHaveAttribute('data-status', 'SOLICITADO');
    await evidence('unidades-insuficientes-con-detalle-por-equipo');

    expect((await getLoan(request, manager, b.loan.id)).status).toBe('SOLICITADO');
    expect((await getLoan(request, manager, a.loan.id)).status).toBe('APROBADO');
  });

  test('CA5 - Unidades comprometidas por otras aprobaciones: 3 unidades, 2 retenidas y una solicitud de 2 se bloquea', async ({
    page,
    request,
    evidence,
  }) => {
    const { far, eq } = ctx;
    const manager = await managerToken(request);
    // La solicitud de 2 unidades se crea primero (al crear se exige disponibilidad); después otras dos retienen 2 de las 3.
    const wanted = await requestLoan(request, 'ca5c', eq.THREE.id, 2, far(26), far(27));
    for (const label of ['ca5a', 'ca5b']) {
      const held = await requestLoan(request, label, eq.THREE.id, 1, far(26), far(27));
      expect((await approveApi(request, manager, held.loan.id)).status()).toBe(200);
    }

    const inbox = await openInbox(page, request, far(26));
    await expect(inbox.card(wanted.loan.id)).toBeVisible();
    const response = await inbox.approve(wanted.loan.id);
    expect(response.status()).toBe(409);
    const body = await problem(response);
    expect(body.code).toBe('INSUFFICIENT_UNITS');
    expect(body.items).toEqual([{ equipmentId: eq.THREE.id, name: eq.THREE.name, requested: 2, available: 1 }]);
    await expect(inbox.cardError(wanted.loan.id)).toContainText('Unidades insuficientes');
    await expect(inbox.shortages(wanted.loan.id)).toContainText(`${eq.THREE.name}: pide 2 y hay 1 disponibles`);
    await evidence('pide-2-y-hay-1-disponible');
    await expect(inbox.statusChip(wanted.loan.id)).toHaveAttribute('data-status', 'SOLICITADO');
    expect((await getLoan(request, manager, wanted.loan.id)).status).toBe('SOLICITADO');
  });

  test('CA6 - Concurrencia: dos aprobaciones simultáneas por la última unidad, solo una pasa', async ({ page, request, evidence }) => {
    const { far, eq } = ctx;
    const a = await requestLoan(request, 'ca6a', eq.RACE.id, 1, far(28), far(28));
    const b = await requestLoan(request, 'ca6b', eq.RACE.id, 1, far(28), far(28));
    const [m1, m2] = [await managerToken(request), await adminToken(request)];

    const [r1, r2] = await Promise.all([approveApi(request, m1, a.loan.id), approveApi(request, m2, b.loan.id)]);
    const statuses = [r1.status(), r2.status()].sort();
    expect(statuses).toEqual([200, 409]);
    const loser = r1.status() === 409 ? r1 : r2;
    const body = await problem(loser);
    expect(body.code).toBe('INSUFFICIENT_UNITS');
    expect(body.items).toEqual([{ equipmentId: eq.RACE.id, name: eq.RACE.name, requested: 1, available: 0 }]);

    const final = [await getLoan(request, m1, a.loan.id), await getLoan(request, m1, b.loan.id)].map((l) => l.status).sort();
    expect(final).toEqual(['APROBADO', 'SOLICITADO']);

    const inbox = await openInbox(page, request, far(28));
    const pending = (await getLoan(request, m1, a.loan.id)).status === 'SOLICITADO' ? a : b;
    await expect(inbox.card(pending.loan.id)).toBeVisible();
    await expect(inbox.total).toHaveText('1 solicitudes');
    await evidence('solo-queda-una-solicitud-pendiente');
    const response = await inbox.approve(pending.loan.id);
    expect(response.status()).toBe(409);
    await expect(inbox.shortages(pending.loan.id)).toContainText('pide 1 y hay 0 disponibles');
    await evidence('la-perdedora-no-se-puede-aprobar');
  });

  test('CA7 - Doble aprobación de la misma solicitud: una responde 200 y la otra 409 sin duplicar la transición', async ({
    page,
    request,
    evidence,
  }) => {
    const { far, eq } = ctx;
    const same = await requestLoan(request, 'ca7a', eq.A3.id, 1, far(29), far(29));
    const [m1, m2] = [await managerToken(request), await adminToken(request)];
    const [r1, r2] = await Promise.all([approveApi(request, m1, same.loan.id), approveApi(request, m2, same.loan.id)]);
    expect([r1.status(), r2.status()].sort()).toEqual([200, 409]);
    const lost = await problem(r1.status() === 409 ? r1 : r2);
    expect(['LOAN_NOT_PENDING', 'CONCURRENT_MODIFICATION']).toContain(lost.code);
    const saved = await getLoan(request, m1, same.loan.id);
    expect(saved.status).toBe('APROBADO');
    expect(saved.statusHistory.filter((h) => h.toStatus === 'APROBADO')).toHaveLength(1);

    // Tarjeta desactualizada: otra persona resuelve la solicitud mientras el encargado la tiene abierta.
    const stale = await requestLoan(request, 'ca7b', eq.A3.id, 1, far(30), far(30));
    const inbox = await openInbox(page, request, far(30));
    await expect(inbox.card(stale.loan.id)).toBeVisible();
    await evidence('tarjeta-abierta-antes-de-que-otra-persona-resuelva');
    expect((await approveApi(request, m1, stale.loan.id)).status()).toBe(200);
    const response = await inbox.approve(stale.loan.id);
    expect(response.status()).toBe(409);
    expect((await problem(response)).code).toBe('LOAN_NOT_PENDING');
    await expect(inbox.cardError(stale.loan.id)).toContainText('Solo se resuelven solicitudes pendientes');
    await expect(inbox.cardError(stale.loan.id)).toContainText('ya fue resuelta por otra persona');
    await evidence('mensaje-de-solicitud-ya-resuelta');
    await inbox.cardRefresh(stale.loan.id).click();
    await expect(inbox.card(stale.loan.id)).toHaveCount(0);
    await expect(inbox.empty).toBeVisible();
    await evidence('bandeja-actualizada-sin-la-solicitud');
  });

  test('CA8 - Solicitud que no está pendiente: aprobar un RECHAZADO o rechazar un APROBADO responde "Solo se resuelven solicitudes pendientes"', async ({
    page,
    request,
    evidence,
  }) => {
    const { far, eq } = ctx;
    const manager = await managerToken(request);
    const rejected = await requestLoan(request, 'ca8a', eq.A3.id, 1, far(31), far(31));
    expect((await rejectApi(request, manager, rejected.loan.id, 'No hay disponibilidad')).status()).toBe(200);
    const approvedLoan = await requestLoan(request, 'ca8b', eq.A3.id, 1, far(31), far(31));
    expect((await approveApi(request, manager, approvedLoan.loan.id)).status()).toBe(200);

    const approveRejected = await approveApi(request, manager, rejected.loan.id);
    expect(approveRejected.status()).toBe(409);
    expect(await problem(approveRejected)).toMatchObject({ code: 'LOAN_NOT_PENDING', detail: 'Solo se resuelven solicitudes pendientes' });
    const rejectApproved = await rejectApi(request, manager, approvedLoan.loan.id, 'Equipo ya no disponible');
    expect(rejectApproved.status()).toBe(409);
    expect(await problem(rejectApproved)).toMatchObject({ code: 'LOAN_NOT_PENDING', detail: 'Solo se resuelven solicitudes pendientes' });
    expect((await getLoan(request, manager, rejected.loan.id)).status).toBe('RECHAZADO');
    expect((await getLoan(request, manager, approvedLoan.loan.id)).status).toBe('APROBADO');

    // En la bandeja, un APROBADO y un RECHAZADO no ofrecen acciones.
    const inbox = await openInbox(page, request, far(31));
    await inbox.filter({ status: 'APROBADO' });
    await expect(inbox.card(approvedLoan.loan.id)).toBeVisible();
    await expect(inbox.statusChip(approvedLoan.loan.id)).toHaveAttribute('data-status', 'APROBADO');
    await expect(inbox.approveButton(approvedLoan.loan.id)).toHaveCount(0);
    await expect(inbox.rejectButton(approvedLoan.loan.id)).toHaveCount(0);
    await evidence('aprobado-sin-botones-para-rechazar');
    await inbox.filter({ status: 'RECHAZADO' });
    await expect(inbox.reasonText(rejected.loan.id)).toContainText('Motivo: No hay disponibilidad');
    await expect(inbox.approveButton(rejected.loan.id)).toHaveCount(0);
    await evidence('rechazado-sin-botones-y-con-motivo');
  });

  test('CA9 - Permisos: el ESTUDIANTE no ve la bandeja y la API responde 403 "Acceso denegado"; ENCARGADO y ADMIN sí', async ({
    page,
    request,
    evidence,
  }) => {
    const { far, eq } = ctx;
    const owner = await requestLoan(request, 'ca9', eq.A3.id, 1, far(32), far(32));
    await loginAs(page, request, owner.student, owner.student.password);
    const shell = new AppShell(page);
    await expect(shell.nav('nav-inbox')).toHaveCount(0);
    await evidence('estudiante-sin-enlace-a-la-bandeja');
    await page.goto('/loans/inbox');
    await expect(page).toHaveURL(/\/access-denied$/);
    await expect(shell.accessDeniedMessage).toHaveText('Acceso denegado');
    await expect(new InboxPage(page).page).toHaveCount(0);
    await evidence('guardia-de-ruta-acceso-denegado');

    const studentToken = await apiLogin(request, owner.student, owner.student.password);
    for (const response of [
      await approveApi(request, studentToken, owner.loan.id),
      await rejectApi(request, studentToken, owner.loan.id, 'Intento de estudiante'),
      await request.get('/api/loans', { headers: bearer(studentToken) }),
    ]) {
      expect(response.status()).toBe(403);
      expect(await problem(response)).toMatchObject({ code: 'ACCESS_DENIED', detail: 'Acceso denegado' });
    }
    const admin = await adminToken(request);
    expect((await getLoan(request, admin, owner.loan.id)).status).toBe('SOLICITADO');

    // ADMIN y ENCARGADO sí listan y aprueban (RN-05a.6).
    const list = await request.get(`/api/loans?from=${far(32)}&to=${far(32)}`, { headers: bearer(admin) });
    expect(list.status()).toBe(200);
    expect(((await list.json()) as { content: { id: number }[] }).content.map((l) => l.id)).toContain(owner.loan.id);
    const approved = await approveApi(request, admin, owner.loan.id);
    expect(approved.status()).toBe(200);
    expect((await getLoan(request, admin, owner.loan.id)).statusHistory.at(-1)).toMatchObject({
      toStatus: 'APROBADO',
      changedBy: 'Administrador Demo',
    });
  });

  test('CA10 - Equipo en mantenimiento: aprobar se bloquea con "Equipo no disponible" y rechazar sí se permite', async ({
    page,
    request,
    evidence,
  }) => {
    const { far, eq } = ctx;
    const admin = await adminToken(request);
    const keep = await requestLoan(request, 'ca10a', eq.MAINT.id, 1, far(33), far(33));
    const drop = await requestLoan(request, 'ca10b', eq.MAINT.id, 1, far(33), far(33));
    const current = (await (await request.get(`/api/equipment/${eq.MAINT.id}`, { headers: bearer(admin) })).json()) as ApiEquipment;
    const put = await request.put(`/api/equipment/${eq.MAINT.id}`, { headers: bearer(admin), data: { ...current, status: 'MANTENIMIENTO' } });
    expect(put.status(), await put.text()).toBe(200);

    const inbox = await openInbox(page, request, far(33));
    await expect(inbox.card(keep.loan.id)).toBeVisible();
    const response = await inbox.approve(keep.loan.id);
    expect(response.status()).toBe(409);
    expect((await problem(response)).code).toBe('EQUIPMENT_UNAVAILABLE');
    await expect(inbox.cardError(keep.loan.id)).toContainText('Equipo no disponible');
    await expect(inbox.statusChip(keep.loan.id)).toHaveAttribute('data-status', 'SOLICITADO');
    await evidence('equipo-no-disponible-al-aprobar');

    const rejection = await inbox.reject(drop.loan.id, 'Equipo en mantenimiento');
    expect(rejection.status()).toBe(200);
    await expect(inbox.statusChip(drop.loan.id)).toHaveAttribute('data-status', 'RECHAZADO');
    await evidence('rechazar-si-esta-permitido');
    expect((await getLoan(request, await managerToken(request), keep.loan.id)).status).toBe('SOLICITADO');
  });

  test('CA11 - Rango ya terminado o ya iniciado: aprobar se bloquea y la bandeja no lista esas SOLICITADO', async ({
    page,
    request,
    evidence,
  }) => {
    test.skip(!sqlAvailable(), SQL_SKIP_REASON);
    const { day, eq } = ctx;
    // La API no crea solicitudes con inicio pasado (HU-04): se insertan por SQL en el stack desechable.
    const ended = await newStudent(request, 'ca11a');
    const started = await newStudent(request, 'ca11b');
    const endedId = insertLoan({ equipmentId: eq.A3.id, quantity: 1, status: 'SOLICITADO', start: day(-5), end: day(-3), studentEmail: ended.email });
    const startedId = insertLoan({ equipmentId: eq.A3.id, quantity: 1, status: 'SOLICITADO', start: day(-1), end: day(1), studentEmail: started.email });
    const manager = await managerToken(request);

    const e = await approveApi(request, manager, endedId);
    expect(e.status()).toBe(409);
    expect(await problem(e)).toMatchObject({ code: 'LOAN_ALREADY_ENDED', detail: 'La solicitud ya terminó' });
    const s = await approveApi(request, manager, startedId);
    expect(s.status()).toBe(409);
    expect(await problem(s)).toMatchObject({ code: 'LOAN_ALREADY_STARTED', detail: 'La solicitud ya inició' });
    expect((await getLoan(request, manager, endedId)).status).toBe('SOLICITADO');
    expect((await getLoan(request, manager, startedId)).status).toBe('SOLICITADO');

    // RN-05a.8 dice que una solicitud con inicio pasado "sí puede rechazarse", pero la decisión de BD (A-12,
    // chk_loans_closure_timing) la trata como cerrada: el backend responde 409 LOAN_NOT_PENDING. Se prueba lo implementado.
    const r = await rejectApi(request, manager, endedId, 'Solicitud vencida sin resolver');
    expect(r.status()).toBe(409);
    expect(await problem(r)).toMatchObject({ code: 'LOAN_NOT_PENDING', detail: 'Solo se resuelven solicitudes pendientes' });
    expect((await getLoan(request, manager, endedId)).status).toBe('SOLICITADO');

    // La bandeja no las lista (ni por defecto ni filtrando por su fecha de inicio).
    const api = await request.get(`/api/loans?from=${day(-6)}&to=${day(1)}&size=50`, { headers: bearer(manager) });
    const ids = ((await api.json()) as { content: { id: number }[] }).content.map((l) => l.id);
    expect(ids).not.toContain(endedId);
    expect(ids).not.toContain(startedId);

    const inbox = await openInbox(page, request, day(-6), day(-1));
    await expect(inbox.empty).toBeVisible();
    await expect(inbox.card(endedId)).toHaveCount(0);
    await expect(inbox.card(startedId)).toHaveCount(0);
    await evidence('la-bandeja-no-lista-solicitudes-con-inicio-pasado');
  });

  test('CA12 - Inicio hoy sí se aprueba; la aprobación de 1 día de las 9:00 AM tiene plazo de 2 horas y no se cruza con otra del día siguiente', async ({
    page,
    request,
    evidence,
  }) => {
    const { day, eq, today } = ctx;
    const next = await requestLoan(request, 'ca12b', eq.SPAN.id, 1, day(1), day(1));
    const manager = await managerToken(request);
    expect((await approveApi(request, manager, next.loan.id)).status()).toBe(200);
    const todays = await requestLoan(request, 'ca12a', eq.SPAN.id, 1, today, today);

    const inbox = await openInbox(page, request, today);
    await expect(inbox.card(todays.loan.id)).toBeVisible();
    const response = await inbox.approve(todays.loan.id);
    expect(response.status()).toBe(200);
    const body = (await response.json()) as LoanBody;
    expect(body.status).toBe('APROBADO');
    // Aprobada dentro del horario y antes de las 3:00 PM: 2 horas de servicio desde la aprobación, el mismo día.
    expect(body.pickupDeadline?.slice(0, 10)).toBe(today);
    expect(secondsOfDay(body.pickupDeadline as string) - secondsOfDay(body.approvedAt as string)).toBe(7200);
    await expect(inbox.pickup(todays.loan.id)).toContainText('Plazo de recogida');
    await expect(inbox.approver(todays.loan.id)).toContainText('Aprobada por Encargado Uno Demo');
    await evidence('inicio-hoy-aprobada-con-plazo-de-2-horas');
    // El plazo no cruza al día siguiente: la unidad de la otra solicitud (día siguiente) no se tocó.
    expect((await getLoan(request, manager, next.loan.id)).status).toBe('APROBADO');
  });

  test('CA13 - Bandeja: filtros por estado y fechas, orden sin sufijo, paginación de 20 y rango inválido', async ({
    page,
    request,
    evidence,
  }) => {
    test.setTimeout(120_000);
    const { far, eq } = ctx;
    const w = far(60);
    // 24 solicitudes (8 estudiantes x 3): 21 con inicio w y 3 con inicio w+1.
    const ids: number[] = [];
    for (let s = 0; s < 8; s++) {
      const student = await newStudent(request, `ca13s${s}`);
      const token = await apiLogin(request, student, student.password);
      for (let n = 0; n < 3; n++) {
        const start = s * 3 + n < 21 ? w : far(61);
        const res = await request.post('/api/loans', {
          headers: bearer(token),
          data: { startDate: start, endDate: start, items: [{ equipmentId: eq.MANY.id, quantity: 1 }] },
        });
        expect(res.status(), await res.text()).toBe(201);
        ids.push(((await res.json()) as LoanBody).id);
      }
    }
    const lastOfNext = ids[ids.length - 1];

    await loginAs(page, request, DEMO_ACCOUNTS.encargado1, seedPassword());
    const inbox = new InboxPage(page);
    const lists: URL[] = [];
    page.on('request', (r) => {
      const url = new URL(r.url());
      if (url.pathname === '/api/loans' && r.method() === 'GET') lists.push(url);
    });
    await inbox.open();
    // Contrato: la primera carga pide SOLICITADO, orden "startDate" sin sufijo, página 0 de tamaño 20.
    expect(lists[0].searchParams.get('status')).toBe('SOLICITADO');
    expect(lists[0].searchParams.get('sort')).toBe('startDate');
    expect(lists[0].searchParams.get('page')).toBe('0');
    expect(lists[0].searchParams.get('size')).toBe('20');
    expect(lists[0].searchParams.has('from')).toBe(false);
    await evidence('bandeja-sin-filtros-estado-solicitado');

    const first = await inbox.filter({ from: w, to: far(61) });
    expect(first.status()).toBe(200);
    await expect(inbox.total).toHaveText('24 solicitudes');
    await expect(inbox.list.locator('article')).toHaveCount(20);
    await expect(inbox.pageInfo).toHaveText('Página 1 de 2');
    await expect(inbox.previous).toBeDisabled();
    await evidence('pagina-1-de-2-con-20-solicitudes');

    const [second] = await Promise.all([page.waitForResponse((r) => new URL(r.url()).pathname === '/api/loans'), inbox.next.click()]);
    expect(second.status()).toBe(200);
    await expect(inbox.pageInfo).toHaveText('Página 2 de 2');
    await expect(inbox.list.locator('article')).toHaveCount(4);
    await expect(inbox.card(lastOfNext)).toBeVisible();
    await expect(inbox.next).toBeDisabled();
    await evidence('pagina-2-de-2-con-4-solicitudes');

    // Un solo día de inicio y orden por fecha de solicitud.
    await inbox.filter({ from: far(61), to: far(61), sort: 'createdAt' });
    const sorted = lists.at(-1) as URL;
    expect(sorted.searchParams.get('sort')).toBe('createdAt');
    expect(sorted.searchParams.get('page')).toBe('0');
    await expect(inbox.total).toHaveText('3 solicitudes');
    await expect(inbox.pageInfo).toHaveText('Página 1 de 1');
    await evidence('filtro-por-un-dia-y-orden-por-fecha-de-solicitud');

    // Otro estado sin resultados: mensaje vacío con el estado.
    await inbox.filter({ status: 'RECHAZADO' });
    await expect(inbox.empty).toContainText('No hay solicitudes en estado Rechazado con esos filtros');
    await evidence('estado-rechazado-sin-resultados');

    // Rango invertido: error local y sin petición.
    const before = lists.length;
    await inbox.from.fill(far(62));
    await inbox.to.fill(far(60));
    await inbox.apply.click();
    await expect(inbox.rangeError).toHaveText('La fecha final no puede ser anterior a la inicial');
    expect(lists).toHaveLength(before);
    await evidence('rango-invalido-sin-consulta');
  });

  test('CA14 - Contrato: el backend acepta POST /approval con cuerpo {} y sin cuerpo, y /rejection exige el campo reason', async ({
    page,
    request,
    evidence,
  }) => {
    const { far, eq } = ctx;
    const manager = await managerToken(request);
    const withBody = await requestLoan(request, 'ca14a', eq.A3.id, 1, far(70), far(70));
    const noBody = await requestLoan(request, 'ca14b', eq.A3.id, 1, far(70), far(70));
    const wrong = await requestLoan(request, 'ca14c', eq.A3.id, 1, far(70), far(70));
    expect((await approveApi(request, manager, withBody.loan.id, {})).status()).toBe(200);
    expect((await approveApi(request, manager, noBody.loan.id, null)).status()).toBe(200);
    const missing = await request.post(`/api/loans/${wrong.loan.id}/rejection`, { headers: bearer(manager), data: {} });
    expect(missing.status()).toBe(400);
    expect((await problem(missing)).errors?.[0].field).toBe('reason');
    const unknown = await approveApi(request, manager, 999_999_999);
    expect(unknown.status()).toBe(404);
    expect((await problem(unknown)).code).toBe('LOAN_NOT_FOUND');

    // Las dos aprobaciones (con `{}` y sin cuerpo) quedan APROBADO; la del rechazo sin `reason` sigue pendiente.
    const inbox = await openInbox(page, request, far(70));
    await inbox.filter({ status: 'APROBADO' });
    await expect(inbox.statusChip(withBody.loan.id)).toHaveAttribute('data-status', 'APROBADO');
    await expect(inbox.statusChip(noBody.loan.id)).toHaveAttribute('data-status', 'APROBADO');
    await evidence('aprobaciones-con-cuerpo-vacio-y-sin-cuerpo');
    await inbox.filter({ status: 'SOLICITADO' });
    await expect(inbox.card(wrong.loan.id)).toBeVisible();
    await evidence('rechazo-sin-motivo-no-cambia-la-solicitud');
  });
});

/** Segundo inicio de sesión en la misma página (el reloj ya quedó alineado con el backend). */
async function loginAsStudentSameClock(page: Page, student: Student): Promise<void> {
  const login = new LoginPage(page);
  await login.goto();
  await login.fill(student.email, student.password);
  const response = await login.submitAndWaitForResponse();
  expect(response.status()).toBe(200);
  await expect(page).toHaveURL(/\/catalog$/);
}

// ------------------------------------------------------------------------------------------ pickupDeadline en Bogotá
test.describe('HU-05a Plazo de recogida en hora de Bogotá con el navegador en otra zona', () => {
  test.use({ timezoneId: 'Asia/Tokyo' });
  let ctx: Context;

  test.beforeAll(async ({ request }) => {
    ctx = await setup(request, { TZ1: 3 });
  });

  test('CA15 - El plazo se muestra a las 10:00 a. m. de Bogotá aunque el navegador esté en Tokio', async ({ page, request, evidence }) => {
    const { far, eq } = ctx;
    const { loan } = await requestLoan(request, 'ca15', eq.TZ1.id, 1, far(80), far(80));
    const inbox = await openInbox(page, request, far(80));
    expect(await page.evaluate(() => Intl.DateTimeFormat().resolvedOptions().timeZone)).toBe('Asia/Tokyo');
    const response = await inbox.approve(loan.id);
    expect(response.status()).toBe(200);
    expect(((await response.json()) as LoanBody).pickupDeadline).toBe(`${far(80)}T10:00:00-05:00`);
    await expect(inbox.pickup(loan.id)).toContainText(clockText(10));
    await expect(inbox.pickup(loan.id)).toContainText(shortDate(far(80)).replace(/^0/, ''));
    await evidence('plazo-10-am-de-bogota-con-navegador-en-tokio');
  });
});

// --------------------------------------------------------------------------------------- reloj de las 15:02 (tarde)
test.describe('HU-05a Aprobación tardía (después de las 3:00 PM)', () => {
  test.skip(!TARDE_URL, 'Requiere E2E_BASE_URL_TARDE: copia del stack con reloj fijo de arranque a las 15:02 (prestalab.clock.fixed-start).');
  test.use({ baseURL: TARDE_URL });
  let ctx: Context;

  test.beforeAll(async ({ request }) => {
    ctx = await setup(request, { LATE1: 1, LATE2: 3 });
  });

  const inWindow = async (request: APIRequestContext): Promise<boolean> => {
    const sec = secondsOfDay(await backendNow(request));
    return sec > 15 * 3600 && sec < 16.9 * 3600;
  };

  test('CA16 - Un préstamo de 1 día aprobado después de las 3:00 PM tiene plazo hasta las 10:00 AM del día siguiente', async ({
    page,
    request,
    evidence,
  }) => {
    test.skip(!(await inWindow(request)), 'El reloj tardío ya salió de la ventana 15:00-17:00: reinicie api-tarde.');
    const { today, day, eq } = ctx;
    const { loan } = await requestLoan(request, 'ca16', eq.LATE2.id, 1, today, today);
    const inbox = await openInbox(page, request, today);
    await expect(inbox.card(loan.id)).toBeVisible();
    const response = await inbox.approve(loan.id);
    expect(response.status()).toBe(200);
    const body = (await response.json()) as LoanBody;
    expect(secondsOfDay(body.approvedAt as string)).toBeGreaterThan(15 * 3600);
    expect(body.pickupDeadline).toBe(`${day(1)}T10:00:00-05:00`);
    await expect(inbox.pickup(loan.id)).toContainText(shortDate(day(1)).replace(/^0/, ''));
    await expect(inbox.pickup(loan.id)).toContainText(clockText(10));
    await evidence('plazo-hasta-las-10-am-del-dia-siguiente');
  });

  test('CA17 - Retención que cruza al día siguiente: con B aprobada para mañana, aprobar A (1 día, hoy, tarde) se bloquea', async ({
    page,
    request,
    evidence,
  }) => {
    test.skip(!(await inWindow(request)), 'El reloj tardío ya salió de la ventana 15:00-17:00: reinicie api-tarde.');
    const { today, day, eq } = ctx;
    const manager = await managerToken(request);
    const b = await requestLoan(request, 'ca17b', eq.LATE1.id, 1, day(1), day(1));
    expect((await approveApi(request, manager, b.loan.id)).status()).toBe(200);
    const a = await requestLoan(request, 'ca17a', eq.LATE1.id, 1, today, today);

    const inbox = await openInbox(page, request, today);
    await expect(inbox.card(a.loan.id)).toBeVisible();
    const response = await inbox.approve(a.loan.id);
    expect(response.status()).toBe(409);
    expect((await problem(response)).code).toBe('INSUFFICIENT_UNITS');
    await expect(inbox.cardError(a.loan.id)).toContainText('Unidades insuficientes');
    await expect(inbox.shortages(a.loan.id)).toContainText('pide 1 y hay 0 disponibles');
    await expect(inbox.statusChip(a.loan.id)).toHaveAttribute('data-status', 'SOLICITADO');
    await evidence('a-se-bloquea-porque-retendria-hasta-manana');
    expect((await getLoan(request, manager, b.loan.id)).status).toBe('APROBADO');
  });
});

// ------------------------------------------------------------------------------------ reloj de las 17:01 (fuera de horario)
test.describe('HU-05a Aprobación fuera de horario (después de las 5:00 PM)', () => {
  test.skip(!NOCHE_URL, 'Requiere E2E_BASE_URL_NOCHE: copia del stack con reloj fijo de arranque a las 17:01 (prestalab.clock.fixed-start).');
  test.use({ baseURL: NOCHE_URL });
  let ctx: Context;

  test.beforeAll(async ({ request }) => {
    ctx = await setup(request, { NIGHT: 3 });
  });

  test('CA18 - A las 5:01 PM aprobar se bloquea con "Las aprobaciones se hacen de 8:00 AM a 5:00 PM" y rechazar sigue permitido', async ({
    page,
    request,
    evidence,
  }) => {
    const now = secondsOfDay(await backendNow(request));
    test.skip(now <= 17 * 3600 || now >= 23.9 * 3600, 'El reloj nocturno salió de la ventana 17:00-24:00: reinicie api-noche.');
    const { day, eq } = ctx;
    const blocked = await requestLoan(request, 'ca18a', eq.NIGHT.id, 1, day(1), day(1));
    const rejectable = await requestLoan(request, 'ca18b', eq.NIGHT.id, 1, day(1), day(1));
    const inbox = await openInbox(page, request, day(1));
    await expect(inbox.card(blocked.loan.id)).toBeVisible();
    const response = await inbox.approve(blocked.loan.id);
    expect(response.status()).toBe(409);
    expect(await problem(response)).toMatchObject({
      code: 'OUTSIDE_APPROVAL_HOURS',
      detail: 'Las aprobaciones se hacen de 8:00 AM a 5:00 PM',
    });
    await expect(inbox.cardError(blocked.loan.id)).toContainText('Las aprobaciones se hacen de 8:00 AM a 5:00 PM');
    await expect(inbox.statusChip(blocked.loan.id)).toHaveAttribute('data-status', 'SOLICITADO');
    await evidence('aprobacion-bloqueada-fuera-de-horario');
    expect((await getLoan(request, await managerToken(request), blocked.loan.id)).status).toBe('SOLICITADO');

    // El horario solo limita las aprobaciones: rechazar a las 5:01 PM sí se puede.
    const rejection = await inbox.reject(rejectable.loan.id, 'Sin cupo para mañana');
    expect(rejection.status()).toBe(200);
    await expect(inbox.statusChip(rejectable.loan.id)).toHaveAttribute('data-status', 'RECHAZADO');
    await evidence('rechazar-fuera-de-horario-si-se-permite');
  });
});
