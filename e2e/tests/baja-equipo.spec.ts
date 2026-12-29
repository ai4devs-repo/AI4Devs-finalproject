import { type APIRequestContext } from '@playwright/test';

import { test, expect } from '../support/evidence';
import { DEMO_ACCOUNTS, seedPassword } from '../support/accounts';
import { apiLogin, bearer } from '../support/api';
import { runJob } from '../support/jobs';
import {
  type Context,
  type LoanBody,
  availableUnits,
  deliveredLoan,
  getLoan,
  loginAs,
  managerToken,
  newStudent,
  problem,
  requestLoan,
  setupContext,
} from '../support/loan-flow';
import { listNotifications } from '../support/notifications';
import { SQL_SKIP_REASON, insertLoan, sqlAvailable } from '../support/sql';
import { AppShell } from '../pages/app-shell.page';
import { InventoryPage } from '../pages/inventory.page';
import { MyRequestsPage } from '../pages/my-requests.page';
import { SearchPage } from '../pages/search.page';

test.use({ funcionalidad: 'baja-equipo' });

// PLAB-23 (HU-02b): baja lógica de un equipo (DELETE /api/equipment/{id}, ENCARGADO y ADMIN). Equipos y estudiantes
// propios de la ejecución; el navegador usa encargado1 y la API, encargado2 (una sola sesión por cuenta). Los préstamos
// VENCIDO, DEVUELTO y los APROBADO/SOLICITADO con fechas pasadas se siembran por SQL en el stack desechable. Nada se borra
// (A-7): la baja pone deleted_at.
const runId = Date.now().toString(36);
let ctx: Context;

const retire = (request: APIRequestContext, token: string, id: number): ReturnType<APIRequestContext['delete']> =>
  request.delete(`/api/equipment/${id}`, { headers: bearer(token) });

const closureNote = (loan: LoanBody): string | null => (loan as unknown as { closureNote: string | null }).closureNote;

test.describe('PLAB-23 Baja de equipo', () => {
  test.beforeAll(async ({ request }) => {
    ctx = await setupContext(request, runId, {
      RET: 3, HOLD_E: 3, HOLD_A: 3, HOLD_V: 3, MULTI_A: 3, MULTI_B: 3, GONE: 3, STU: 3, PAST: 3, LATE: 3,
    });
  });

  test('CA1 - Dar de baja un equipo sin préstamos activos: desaparece del inventario y del catálogo y sus DEVUELTO se conservan @smoke', async ({
    page,
    request,
    evidence,
  }) => {
    test.skip(!sqlAvailable(), SQL_SKIP_REASON);
    const { eq, day } = ctx;
    const history = insertLoan({ equipmentId: eq.RET.id, quantity: 1, status: 'DEVUELTO', start: day(-5), end: day(-4) });
    await loginAs(page, request, DEMO_ACCOUNTS.encargado1, seedPassword());
    const inventory = new InventoryPage(page);
    await inventory.open();
    await expect(await inventory.findRow(eq.RET.inventoryCode)).toBeVisible();
    await expect(inventory.retireButton(eq.RET.id)).toHaveText('Dar de baja');
    await inventory.retireButton(eq.RET.id).click();
    await expect(inventory.retireConfirm(eq.RET.id)).toBeVisible();
    await expect(page.getByText('se rechazarán sus solicitudes pendientes')).toBeVisible();
    await evidence('confirmacion-de-la-baja');

    const [response] = await Promise.all([
      page.waitForResponse((r) => r.url().endsWith(`/api/equipment/${eq.RET.id}`) && r.request().method() === 'DELETE'),
      inventory.retireConfirm(eq.RET.id).click(),
    ]);
    expect(response.status()).toBe(200);
    expect(await response.json()).toEqual({ id: eq.RET.id, rejectedLoanIds: [] });
    await expect(inventory.notice).toContainText(`Equipo «${eq.RET.name}» dado de baja`);
    await expect(page.getByTestId(`inventory-row-${eq.RET.id}`)).toHaveCount(0);
    await evidence('equipo-fuera-del-inventario');

    const search = new SearchPage(page);
    await search.open();
    await expect(search.cards.first()).toBeVisible();
    await search.search({ q: eq.RET.name, from: day(1), to: day(2) });
    await expect(search.card(eq.RET.id)).toHaveCount(0);
    await evidence('equipo-fuera-del-catalogo');

    const manager = await managerToken(request);
    expect((await request.get(`/api/equipment/${eq.RET.id}`, { headers: bearer(manager) })).status()).toBe(404);
    expect((await getLoan(request, manager, history)).status).toBe('DEVUELTO');
    const again = await retire(request, manager, eq.RET.id);
    expect(again.status()).toBe(404);
    expect((await problem(again)).code).toBe('EQUIPMENT_NOT_FOUND');
  });

  test('CA2 - Con un préstamo ENTREGADO, APROBADO vigente o VENCIDO: "El equipo tiene préstamos activos" y el equipo sigue en el inventario', async ({
    page,
    request,
    evidence,
  }) => {
    test.skip(!sqlAvailable(), SQL_SKIP_REASON);
    const { eq, today, day } = ctx;
    const delivered = await deliveredLoan(request, ctx, 'ca2e', [{ equipmentId: eq.HOLD_E.id, quantity: 1 }]);
    const approved = await requestLoan(request, runId, 'ca2a', [{ equipmentId: eq.HOLD_A.id, quantity: 1 }], today, day(1));
    const manager = delivered.manager;
    expect((await request.post(`/api/loans/${approved.loan.id}/approval`, { headers: bearer(manager), data: {} })).status()).toBe(200);
    insertLoan({ equipmentId: eq.HOLD_V.id, quantity: 1, status: 'VENCIDO', start: day(-4), end: day(-3) });

    for (const holder of [eq.HOLD_A, eq.HOLD_V]) {
      const response = await retire(request, manager, holder.id);
      expect(response.status(), holder.name).toBe(409);
      expect(await problem(response)).toMatchObject({ code: 'EQUIPMENT_HAS_ACTIVE_LOANS', detail: 'El equipo tiene préstamos activos' });
      expect((await request.get(`/api/equipment/${holder.id}`, { headers: bearer(manager) })).status()).toBe(200);
    }
    expect((await getLoan(request, manager, approved.loan.id)).status).toBe('APROBADO');

    await loginAs(page, request, DEMO_ACCOUNTS.encargado1, seedPassword());
    const inventory = new InventoryPage(page);
    await inventory.open();
    await inventory.findRow(eq.HOLD_E.inventoryCode);
    await inventory.retireButton(eq.HOLD_E.id).click();
    const [response] = await Promise.all([
      page.waitForResponse((r) => r.url().endsWith(`/api/equipment/${eq.HOLD_E.id}`) && r.request().method() === 'DELETE'),
      inventory.retireConfirm(eq.HOLD_E.id).click(),
    ]);
    expect(response.status()).toBe(409);
    expect((await problem(response)).code).toBe('EQUIPMENT_HAS_ACTIVE_LOANS');
    await expect(inventory.retireError(eq.HOLD_E.id)).toHaveText('El equipo tiene préstamos activos');
    await evidence('error-equipo-con-prestamo-entregado');
    await inventory.retireCancel(eq.HOLD_E.id).click();
    await expect(inventory.retireConfirm(eq.HOLD_E.id)).toHaveCount(0);
    await expect(page.getByTestId(`inventory-row-${eq.HOLD_E.id}`)).toBeVisible();
    expect((await getLoan(request, manager, delivered.loan.id)).status).toBe('ENTREGADO');
    await evidence('el-equipo-sigue-en-el-inventario');
  });

  test('CA3 - Una SOLICITADO se rechaza completa con "Equipo dado de baja" aunque tenga otros equipos, y el estudiante ve el motivo', async ({
    page,
    request,
    evidence,
  }) => {
    const { eq, day } = ctx;
    const { student, loan } = await requestLoan(
      request, runId, 'ca3',
      [{ equipmentId: eq.MULTI_A.id, quantity: 1 }, { equipmentId: eq.MULTI_B.id, quantity: 2 }],
      day(2), day(3),
    );
    const manager = await managerToken(request);
    const studentToken = await apiLogin(request, student, student.password);

    await loginAs(page, request, DEMO_ACCOUNTS.encargado1, seedPassword());
    const inventory = new InventoryPage(page);
    await inventory.open();
    await inventory.findRow(eq.MULTI_A.inventoryCode);
    const response = await inventory.retireAndWaitForResponse(eq.MULTI_A.id);
    expect(response.status(), await response.text()).toBe(200);
    expect(await response.json()).toEqual({ id: eq.MULTI_A.id, rejectedLoanIds: [loan.id] });
    await expect(inventory.notice).toContainText(`Equipo «${eq.MULTI_A.name}» dado de baja. Se rechazó 1 solicitud pendiente`);
    await evidence('baja-con-una-solicitud-rechazada');

    const rejected = await getLoan(request, manager, loan.id);
    expect(rejected.status).toBe('RECHAZADO');
    expect(closureNote(rejected)).toBe('Equipo dado de baja');
    expect(rejected.statusHistory.at(-1)).toMatchObject({ fromStatus: 'SOLICITADO', toStatus: 'RECHAZADO', changedBy: 'Encargado Uno Demo' });
    // La solicitud completa se cierra: el otro equipo conserva todas sus unidades.
    expect(await availableUnits(request, manager, eq.MULTI_B, day(2), day(3))).toBe(3);
    expect(await listNotifications(request, studentToken)).toEqual([]);

    await new AppShell(page).logout();
    await loginAs(page, request, student, student.password, false);
    const mine = new MyRequestsPage(page);
    await mine.open();
    await expect(mine.statusChip(loan.id)).toHaveAttribute('data-status', 'RECHAZADO');
    await expect(mine.reason(loan.id)).toContainText('Equipo dado de baja');
    await evidence('el-estudiante-ve-equipo-dado-de-baja');
  });

  test('CA4 - Solicitar un equipo dado de baja responde "Equipo no disponible" y no se crea nada; el catálogo ya no lo lista', async ({
    page,
    request,
    evidence,
  }) => {
    const { eq, day } = ctx;
    const manager = await managerToken(request);
    expect((await retire(request, manager, eq.GONE.id)).status()).toBe(200);

    const student = await newStudent(request, runId, 'ca4');
    const token = await apiLogin(request, student, student.password);
    const response = await request.post('/api/loans', {
      headers: bearer(token),
      data: { startDate: day(1), endDate: day(2), items: [{ equipmentId: eq.GONE.id, quantity: 1 }] },
    });
    expect(response.status()).toBe(409);
    expect(await problem(response)).toMatchObject({ code: 'EQUIPMENT_UNAVAILABLE', detail: 'Equipo no disponible' });
    const mine = await request.get('/api/loans/mine', { headers: bearer(token) });
    expect(((await mine.json()) as { content: unknown[] }).content).toEqual([]);

    await loginAs(page, request, student, student.password);
    const search = new SearchPage(page);
    await search.open();
    await expect(search.cards.first()).toBeVisible();
    await search.search({ q: eq.GONE.name, from: day(1), to: day(2) });
    await expect(search.card(eq.GONE.id)).toHaveCount(0);
    await expect(search.empty).toBeVisible();
    await evidence('el-catalogo-no-lista-el-equipo-dado-de-baja');
  });

  test('CA5 - Un ESTUDIANTE no puede dar de baja: 403 "Acceso denegado", sin enlace de inventario ni botón', async ({ page, request, evidence }) => {
    const { eq } = ctx;
    const student = await newStudent(request, runId, 'ca5');
    const token = await apiLogin(request, student, student.password);
    const response = await retire(request, token, eq.STU.id);
    expect(response.status()).toBe(403);
    expect(await problem(response)).toMatchObject({ code: 'ACCESS_DENIED', detail: 'Acceso denegado' });
    const manager = await managerToken(request);
    expect((await request.get(`/api/equipment/${eq.STU.id}`, { headers: bearer(manager) })).status()).toBe(200);

    await loginAs(page, request, student, student.password);
    const shell = new AppShell(page);
    await expect(shell.nav('nav-inventory')).toHaveCount(0);
    await page.goto('/inventory');
    await expect(page).toHaveURL(/\/access-denied$/);
    await expect(shell.accessDeniedMessage).toHaveText('Acceso denegado');
    await expect(page.getByTestId(`inventory-retire-${eq.STU.id}`)).toHaveCount(0);
    await evidence('estudiante-sin-acceso-al-inventario');
  });

  test('CA6 - Una SOLICITADO con inicio pasado queda "Sin resolver a tiempo" con historial del sistema, sin contarse como rechazada por la baja', async ({
    page,
    request,
    evidence,
  }) => {
    test.skip(!sqlAvailable(), SQL_SKIP_REASON);
    const { eq, day } = ctx;
    const student = await newStudent(request, runId, 'ca6');
    const id = insertLoan({ equipmentId: eq.PAST.id, quantity: 1, status: 'SOLICITADO', start: day(-1), end: day(0), studentEmail: student.email });
    const manager = await managerToken(request);
    const response = await retire(request, manager, eq.PAST.id);
    expect(response.status(), await response.text()).toBe(200);
    expect(await response.json()).toEqual({ id: eq.PAST.id, rejectedLoanIds: [] });

    const loan = await getLoan(request, manager, id);
    expect(loan.status).toBe('RECHAZADO');
    expect(closureNote(loan)).toBe('Sin resolver a tiempo');
    expect(loan.statusHistory.at(-1)).toMatchObject({ toStatus: 'RECHAZADO', changedBy: null });
    const token = await apiLogin(request, student, student.password);
    expect((await listNotifications(request, token)).map((n) => [n.loanId, n.type])).toEqual([[id, 'SIN_RESOLVER_A_TIEMPO']]);

    await loginAs(page, request, student, student.password);
    const mine = new MyRequestsPage(page);
    await mine.open();
    await expect(mine.statusChip(id)).toHaveAttribute('data-status', 'RECHAZADO');
    await expect(mine.reason(id)).toContainText('Sin resolver a tiempo');
    await evidence('solicitud-pasada-sin-resolver-a-tiempo');
  });

  test('CA7 - Un APROBADO con el plazo de recogida vencido no bloquea la baja y luego se cierra como "No recogido"', async ({ page, request, evidence }) => {
    test.skip(!sqlAvailable(), SQL_SKIP_REASON);
    const { eq, today, day } = ctx;
    const student = await newStudent(request, runId, 'ca7');
    const id = insertLoan({
      equipmentId: eq.LATE.id, quantity: 1, status: 'APROBADO', start: today, end: day(1),
      approvedAt: `${today} 08:00:00`, pickupDeadline: `${today} 08:30:00`, studentEmail: student.email,
    });
    const manager = await managerToken(request);
    expect((await retire(request, manager, eq.LATE.id)).status()).toBe(200);
    await runJob(request, 'pickup-expiration');
    const loan = await getLoan(request, manager, id);
    expect(loan.status).toBe('RECHAZADO');
    expect(closureNote(loan)).toBe('No recogido');

    await loginAs(page, request, student, student.password);
    const mine = new MyRequestsPage(page);
    await mine.open();
    await expect(mine.statusChip(id)).toHaveAttribute('data-status', 'RECHAZADO');
    await expect(mine.reason(id)).toContainText('No recogido');
    await evidence('aprobado-vencido-no-bloquea-y-se-cierra-no-recogido');
  });
});
