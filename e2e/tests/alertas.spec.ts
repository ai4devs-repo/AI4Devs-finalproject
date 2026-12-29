import { type APIRequestContext } from '@playwright/test';

import { test, expect } from '../support/evidence';
import { DEMO_ACCOUNTS, seedPassword } from '../support/accounts';
import { apiLogin, bearer } from '../support/api';
import { runDailyJobs, runJob } from '../support/jobs';
import { type Context, type Student, adminToken, loginAs, managerToken, newStudent, setupContext, shortDate } from '../support/loan-flow';
import { listNotifications, unreadCount } from '../support/notifications';
import { expectNoHorizontalScroll } from '../support/responsive';
import { SQL_SKIP_REASON, insertLoan, sqlAvailable } from '../support/sql';
import { AppShell } from '../pages/app-shell.page';
import { NotificationsPage } from '../pages/notifications.page';

test.use({ funcionalidad: 'alertas' });

// PLAB-16 (H-Alertas). Las alertas las crea el sistema al cerrar un préstamo: SOLICITADO con inicio pasado ->
// "Sin resolver a tiempo" (solo el titular) y APROBADO con el plazo de recogida vencido -> "No recogido" (titular y
// ENCARGADOs). Los préstamos vencidos se siembran por SQL en el stack desechable y las tareas se disparan con
// GET /api/internal/jobs/{name} (CRON_SECRET). El navegador usa encargado1; la API usa encargado2 y el ADMIN (una sola
// sesión por cuenta). Cada prueba crea su propio estudiante, así los contadores son exactos.
const runId = Date.now().toString(36);
let ctx: Context;

interface Seeded {
  student: Student;
  unresolvedId: number;
  notPickedUpId: number;
}

/** Estudiante nuevo con una solicitud sin resolver (inicio ayer) y una aprobada no recogida; ejecuta las tareas. */
async function seedAlerts(request: APIRequestContext, label: string): Promise<Seeded> {
  test.skip(!sqlAvailable(), SQL_SKIP_REASON);
  const { eq, day } = ctx;
  const student = await newStudent(request, runId, label);
  const unresolvedId = insertLoan({ equipmentId: eq.A.id, quantity: 1, status: 'SOLICITADO', start: day(-1), end: day(-1), studentEmail: student.email });
  const notPickedUpId = insertLoan({ equipmentId: eq.B.id, quantity: 2, status: 'APROBADO', start: day(-1), end: day(0), studentEmail: student.email });
  await runDailyJobs(request);
  await runJob(request, 'pickup-expiration');
  return { student, unresolvedId, notPickedUpId };
}

test.describe('PLAB-16 Alertas (campana, bandeja y marcar como leída)', () => {
  test.beforeAll(async ({ request }) => {
    ctx = await setupContext(request, runId, { A: 5, B: 5 });
  });

  test('CA1 - La campana muestra el contador de alertas sin leer y su nombre accesible', async ({ page, request, evidence }) => {
    const { student } = await seedAlerts(request, 'ca1');
    const studentToken = await apiLogin(request, student, student.password);
    expect(await unreadCount(request, studentToken)).toBe(2);

    await loginAs(page, request, student, student.password);
    const shell = new AppShell(page);
    await expect(shell.bell).toBeVisible();
    await expect(shell.bellCount).toHaveText('2');
    await expect(shell.bell).toHaveAccessibleName('Alertas, 2 sin leer');
    await evidence('campana-con-2-alertas-sin-leer');
  });

  test('CA2 - La bandeja lista las alertas del titular: "Sin resolver a tiempo" y "No recogido", con equipo, fechas y motivo', async ({
    page,
    request,
    evidence,
  }) => {
    const { eq, day } = ctx;
    const { student, unresolvedId, notPickedUpId } = await seedAlerts(request, 'ca2');
    await loginAs(page, request, student, student.password);
    const notifications = new NotificationsPage(page);
    const response = await notifications.open();
    expect(response.status()).toBe(200);
    await expect(page).toHaveURL(/\/notifications$/);
    await expect(page.getByRole('heading', { level: 1, name: 'Alertas' })).toBeVisible();
    await expect(notifications.list).toBeVisible();
    await expect(page.getByTestId(/^notification-item-\d+$/)).toHaveCount(2);

    const unresolved = notifications.itemOfLoan(unresolvedId);
    await expect(unresolved).toContainText('Solicitud sin resolver a tiempo');
    await expect(unresolved).toContainText(`${eq.A.name} x 1`);
    await expect(unresolved).toContainText('Motivo: Sin resolver a tiempo');
    await expect(unresolved).toContainText(shortDate(day(-1)));
    await expect(unresolved).toContainText('No leída');

    const notPickedUp = notifications.itemOfLoan(notPickedUpId);
    await expect(notPickedUp).toContainText('Préstamo no recogido');
    await expect(notPickedUp).toContainText(`${eq.B.name} x 2`);
    await expect(notPickedUp).toContainText('Motivo: No recogido');
    await expect(notPickedUp).toContainText(student.fullName);
    await evidence('bandeja-con-las-dos-alertas');
  });

  test('CA3 - Marcar como leída baja el contador de la campana; "solo no leídas" y el estado vacío reflejan el cambio', async ({
    page,
    request,
    evidence,
  }) => {
    const { student, unresolvedId, notPickedUpId } = await seedAlerts(request, 'ca3');
    await loginAs(page, request, student, student.password);
    const notifications = new NotificationsPage(page);
    const shell = new AppShell(page);
    await expect(shell.bellCount).toHaveText('2');
    await notifications.open();

    const first = notifications.itemOfLoan(unresolvedId);
    const firstId = Number(/notification-item-(\d+)/.exec((await first.getAttribute('data-testid')) ?? '')?.[1]);
    expect((await notifications.markAsRead(firstId)).status()).toBe(204);
    await expect(notifications.item(firstId)).toHaveAttribute('data-read', 'true');
    await expect(notifications.readButton(firstId)).toHaveCount(0);
    await expect(shell.bellCount).toHaveText('1');
    await expect(shell.bell).toHaveAccessibleName('Alertas, 1 sin leer');
    await evidence('una-alerta-leida-contador-en-1');

    await notifications.setUnreadOnly(true);
    await expect(page.getByTestId(/^notification-item-\d+$/)).toHaveCount(1);
    await expect(notifications.itemOfLoan(notPickedUpId)).toBeVisible();
    await evidence('solo-no-leidas-muestra-una');

    const second = notifications.itemOfLoan(notPickedUpId);
    const secondId = Number(/notification-item-(\d+)/.exec((await second.getAttribute('data-testid')) ?? '')?.[1]);
    expect((await notifications.markAsRead(secondId)).status()).toBe(204);
    await expect(notifications.empty).toHaveText('No tienes alertas sin leer.');
    await expect(shell.bellCount).toHaveCount(0);
    await expect(shell.bell).toHaveAccessibleName('Alertas, sin alertas nuevas');
    await evidence('todas-leidas-sin-contador-y-estado-vacio');

    await notifications.setUnreadOnly(false);
    await expect(page.getByTestId(/^notification-item-\d+$/)).toHaveCount(2);
  });

  test('CA4 - Un ENCARGADO recibe la alerta de "No recogido" con el estudiante, pero no la de "Sin resolver a tiempo"', async ({
    page,
    request,
    evidence,
  }) => {
    const { eq } = ctx;
    const { student, unresolvedId, notPickedUpId } = await seedAlerts(request, 'ca4');
    await loginAs(page, request, DEMO_ACCOUNTS.encargado1, seedPassword());
    const notifications = new NotificationsPage(page);
    await notifications.open();
    const alert = notifications.itemOfLoan(notPickedUpId);
    await expect(alert).toBeVisible();
    await expect(alert).toContainText('Préstamo no recogido');
    await expect(alert).toContainText(student.fullName);
    await expect(alert).toContainText(`${eq.B.name} x 2`);
    await expect(alert).toContainText('Motivo: No recogido');
    await expect(notifications.itemOfLoan(unresolvedId)).toHaveCount(0);
    await evidence('encargado-ve-no-recogido-y-no-sin-resolver');
  });

  test('CA5 - El ADMIN no recibe alertas de cierres automáticos; las del encargado tampoco se mezclan con las del titular', async ({
    page,
    request,
    evidence,
  }) => {
    const { unresolvedId, notPickedUpId, student } = await seedAlerts(request, 'ca5');
    const admin = await adminToken(request);
    const adminLoans = (await listNotifications(request, admin)).map((n) => n.loanId);
    expect(adminLoans).not.toContain(notPickedUpId);
    expect(adminLoans).not.toContain(unresolvedId);

    const manager = await managerToken(request);
    const managerNotifications = await listNotifications(request, manager);
    expect(managerNotifications.filter((n) => n.loanId === notPickedUpId)).toHaveLength(1);
    expect(managerNotifications.filter((n) => n.loanId === unresolvedId)).toHaveLength(0);

    // Una segunda pasada de las tareas no duplica las alertas.
    await runDailyJobs(request);
    await runJob(request, 'pickup-expiration');
    expect((await listNotifications(request, manager)).filter((n) => n.loanId === notPickedUpId)).toHaveLength(1);
    const studentToken = await apiLogin(request, student, student.password);
    expect((await listNotifications(request, studentToken)).map((n) => n.type).sort()).toEqual(['NO_RECOGIDO', 'SIN_RESOLVER_A_TIEMPO']);

    await loginAs(page, request, student, student.password);
    await expect(new AppShell(page).bellCount).toHaveText('2');
    await evidence('sin-alertas-para-el-admin-y-sin-duplicados');
  });

  test('CA6 - Leer una alerta ajena responde 404 y leer dos veces la propia responde 204 las dos veces', async ({ page, request, evidence }) => {
    const { student } = await seedAlerts(request, 'ca6');
    const stranger = await newStudent(request, runId, 'ca6x');
    const ownToken = await apiLogin(request, student, student.password);
    const strangerToken = await apiLogin(request, stranger, stranger.password);
    const [target] = await listNotifications(request, ownToken);

    const foreign = await request.post(`/api/notifications/${target.id}/read`, { headers: bearer(strangerToken) });
    expect(foreign.status()).toBe(404);
    expect(((await foreign.json()) as { code: string }).code).toBe('NOTIFICATION_NOT_FOUND');
    expect((await listNotifications(request, ownToken)).find((n) => n.id === target.id)?.readAt).toBeNull();

    const first = await request.post(`/api/notifications/${target.id}/read`, { headers: bearer(ownToken) });
    expect(first.status()).toBe(204);
    const readAt = (await listNotifications(request, ownToken)).find((n) => n.id === target.id)?.readAt;
    expect(readAt).not.toBeNull();
    const second = await request.post(`/api/notifications/${target.id}/read`, { headers: bearer(ownToken) });
    expect(second.status()).toBe(204);
    expect((await listNotifications(request, ownToken)).find((n) => n.id === target.id)?.readAt).toBe(readAt);
    expect(await unreadCount(request, ownToken)).toBe(1);

    // Sin sesión no hay acceso.
    expect((await request.get('/api/notifications/unread-count')).status()).toBe(401);
    await loginAs(page, request, stranger, stranger.password);
    await expect(new AppShell(page).bellCount).toHaveCount(0);
    await evidence('la-alerta-ajena-no-se-ve-ni-se-lee');
  });

  test('CA7 - Sin alertas: la campana no muestra contador y la bandeja muestra el estado vacío', async ({ page, request, evidence }) => {
    const fresh = await newStudent(request, runId, 'ca7');
    await loginAs(page, request, fresh, fresh.password);
    const shell = new AppShell(page);
    const notifications = new NotificationsPage(page);
    await expect(shell.bell).toBeVisible();
    await expect(shell.bellCount).toHaveCount(0);
    await expect(shell.bell).toHaveAccessibleName('Alertas, sin alertas nuevas');
    await notifications.open();
    await expect(notifications.empty).toHaveText('No tienes alertas por ahora.');
    await expect(notifications.list).toHaveCount(0);
    await evidence('estado-vacio');
  });

  test('CA8 - A 360 px la campana y la bandeja caben sin desplazamiento horizontal y la campana es táctil (44 px)', async ({
    page,
    request,
    evidence,
  }) => {
    const { student } = await seedAlerts(request, 'ca8');
    await page.setViewportSize({ width: 360, height: 800 });
    await loginAs(page, request, student, student.password);
    const notifications = new NotificationsPage(page);
    const box = await notifications.bell.boundingBox();
    expect(box?.width).toBeGreaterThanOrEqual(44);
    expect(box?.height).toBeGreaterThanOrEqual(44);
    await expectNoHorizontalScroll(page);
    await notifications.open();
    await expect(page.getByTestId(/^notification-item-\d+$/)).toHaveCount(2);
    await expectNoHorizontalScroll(page);
    await evidence('bandeja-a-360-px');
  });
});
