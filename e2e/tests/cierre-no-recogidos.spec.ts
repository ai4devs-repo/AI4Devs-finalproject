import { test, expect } from '../support/evidence';
import { apiLogin, bearer } from '../support/api';
import { runDailyJobs, runJob } from '../support/jobs';
import {
  type Context,
  adminToken,
  availableUnits,
  getLoan,
  loginAs,
  managerToken,
  newStudent,
  problem,
  setupContext,
} from '../support/loan-flow';
import { listNotifications } from '../support/notifications';
import { SQL_SKIP_REASON, insertLoan, sqlAvailable } from '../support/sql';
import { AppShell } from '../pages/app-shell.page';
import { MyRequestsPage } from '../pages/my-requests.page';
import { NotificationsPage } from '../pages/notifications.page';

test.use({ funcionalidad: 'cierre-no-recogidos' });

// PLAB-24 (HU-05e): un APROBADO cuyo plazo de recogida venció pasa solo a RECHAZADO "No recogido" y avisa al titular y a
// los ENCARGADOs. La tarea se dispara con GET /api/internal/jobs/pickup-expiration (CRON_SECRET). Los APROBADO con plazo
// vencido no se pueden crear por la API (el reloj del stack no avanza lo suficiente), así que se siembran por SQL en el
// stack desechable, con el plazo antes de "ahora" (08:30 de hoy; el reloj del stack arranca a las 09:00).
const runId = Date.now().toString(36);
let ctx: Context;

const EXPIRED = (today: string): string => `${today} 08:30:00`;
const VALID = (today: string): string => `${today} 23:00:00`;

test.describe('PLAB-24 Cierre de préstamos no recogidos', () => {
  test.beforeAll(async ({ request }) => {
    ctx = await setupContext(request, runId, { PICK: 30, KEEP: 30, DELIV: 30, FREE: 3, LATE: 30 });
  });

  test('CA1 - Un APROBADO con el plazo vencido pasa a RECHAZADO "No recogido", con historial del sistema, y el estudiante lo ve @smoke', async ({
    page,
    request,
    evidence,
  }) => {
    test.skip(!sqlAvailable(), SQL_SKIP_REASON);
    const { eq, today, day } = ctx;
    const student = await newStudent(request, runId, 'ca1');
    const id = insertLoan({
      equipmentId: eq.PICK.id, quantity: 2, status: 'APROBADO', start: today, end: day(1),
      approvedAt: `${today} 08:00:00`, pickupDeadline: EXPIRED(today), studentEmail: student.email,
    });
    const manager = await managerToken(request);
    expect((await getLoan(request, manager, id)).status).toBe('APROBADO');

    await runJob(request, 'pickup-expiration');

    const loan = await getLoan(request, manager, id);
    expect(loan.status).toBe('RECHAZADO');
    expect((loan as unknown as { closureNote: string }).closureNote).toBe('No recogido');
    expect(loan.statusHistory.at(-1)).toMatchObject({ fromStatus: 'APROBADO', toStatus: 'RECHAZADO', changedBy: null });

    await loginAs(page, request, student, student.password);
    const mine = new MyRequestsPage(page);
    await mine.open();
    await expect(mine.statusChip(id)).toHaveAttribute('data-status', 'RECHAZADO');
    await expect(mine.reason(id)).toContainText('No recogido');
    await evidence('mis-solicitudes-rechazada-no-recogido');
  });

  test('CA2 - Un APROBADO con el plazo vigente no se cierra, ni con la tarea de recogida ni con la revisión diaria', async ({ request, page, evidence }) => {
    test.skip(!sqlAvailable(), SQL_SKIP_REASON);
    const { eq, today, day } = ctx;
    const student = await newStudent(request, runId, 'ca2');
    const id = insertLoan({
      equipmentId: eq.KEEP.id, quantity: 1, status: 'APROBADO', start: today, end: day(1),
      approvedAt: `${today} 08:00:00`, pickupDeadline: VALID(today), studentEmail: student.email,
    });
    await runJob(request, 'pickup-expiration');
    await runDailyJobs(request);
    const manager = await managerToken(request);
    const loan = await getLoan(request, manager, id);
    expect(loan.status).toBe('APROBADO');
    const token = await apiLogin(request, student, student.password);
    expect(await listNotifications(request, token)).toEqual([]);

    await loginAs(page, request, student, student.password);
    const mine = new MyRequestsPage(page);
    await mine.open();
    await expect(mine.statusChip(id)).toHaveAttribute('data-status', 'APROBADO');
    await expect(new AppShell(page).bellCount).toHaveCount(0);
    await evidence('aprobado-con-plazo-vigente-sigue-aprobado');
  });

  test('CA3 - La revisión diaria (00:05) no cierra un APROBADO por plazo vencido: eso lo hace solo la tarea de recogida', async ({ request, page, evidence }) => {
    test.skip(!sqlAvailable(), SQL_SKIP_REASON);
    const { eq, today, day } = ctx;
    const student = await newStudent(request, runId, 'ca3');
    const id = insertLoan({
      equipmentId: eq.LATE.id, quantity: 1, status: 'APROBADO', start: today, end: day(1),
      approvedAt: `${today} 08:00:00`, pickupDeadline: EXPIRED(today), studentEmail: student.email,
    });
    await runDailyJobs(request);
    const manager = await managerToken(request);
    expect((await getLoan(request, manager, id)).status).toBe('APROBADO');
    await runJob(request, 'pickup-expiration');
    expect((await getLoan(request, manager, id)).status).toBe('RECHAZADO');

    await loginAs(page, request, student, student.password);
    const mine = new MyRequestsPage(page);
    await mine.open();
    await expect(mine.statusChip(id)).toHaveAttribute('data-status', 'RECHAZADO');
    await evidence('solo-la-tarea-de-recogida-cierra-el-aprobado');
  });

  test('CA4 - El titular y los ENCARGADOs reciben la alerta "Préstamo no recogido" con equipo, fechas y motivo; el ADMIN no', async ({
    page,
    request,
    evidence,
  }) => {
    test.skip(!sqlAvailable(), SQL_SKIP_REASON);
    const { eq, today, day } = ctx;
    const student = await newStudent(request, runId, 'ca4');
    const id = insertLoan({
      equipmentId: eq.PICK.id, quantity: 3, status: 'APROBADO', start: today, end: day(1),
      approvedAt: `${today} 08:00:00`, pickupDeadline: EXPIRED(today), studentEmail: student.email,
    });
    await runJob(request, 'pickup-expiration');

    const manager = await managerToken(request);
    const forManager = (await listNotifications(request, manager)).filter((n) => n.loanId === id);
    expect(forManager).toHaveLength(1);
    expect(forManager[0]).toMatchObject({
      type: 'NO_RECOGIDO', requester: student.fullName, reason: 'No recogido', startDate: today, endDate: day(1), readAt: null,
      items: [{ name: eq.PICK.name, quantity: 3 }],
    });
    const admin = await adminToken(request);
    expect((await listNotifications(request, admin)).filter((n) => n.loanId === id)).toHaveLength(0);
    const token = await apiLogin(request, student, student.password);
    expect((await listNotifications(request, token)).filter((n) => n.loanId === id)).toHaveLength(1);

    await loginAs(page, request, student, student.password);
    const notifications = new NotificationsPage(page);
    await expect(new AppShell(page).bellCount).toHaveText('1');
    await notifications.open();
    const alert = notifications.itemOfLoan(id);
    await expect(alert).toContainText('Préstamo no recogido');
    await expect(alert).toContainText(`${eq.PICK.name} x 3`);
    await expect(alert).toContainText('Motivo: No recogido');
    await evidence('alerta-del-titular-no-recogido');
  });

  test('CA5 - Un préstamo ENTREGADO no se cierra por no recogido', async ({ request, page, evidence }) => {
    test.skip(!sqlAvailable(), SQL_SKIP_REASON);
    const { eq, day } = ctx;
    const student = await newStudent(request, runId, 'ca5');
    const id = insertLoan({ equipmentId: eq.DELIV.id, quantity: 1, status: 'ENTREGADO', start: day(-2), end: day(-1), studentEmail: student.email });
    await runJob(request, 'pickup-expiration');
    await runDailyJobs(request);
    const manager = await managerToken(request);
    expect((await getLoan(request, manager, id)).status).toBe('ENTREGADO');
    const token = await apiLogin(request, student, student.password);
    expect(await listNotifications(request, token)).toEqual([]);

    await loginAs(page, request, student, student.password);
    const mine = new MyRequestsPage(page);
    await mine.open();
    await expect(mine.statusChip(id)).toHaveAttribute('data-status', 'ENTREGADO');
    await evidence('entregado-sigue-entregado');
  });

  test('CA6 - Tras el cierre las unidades quedan libres, el estudiante puede volver a solicitar y la entrega del cerrado responde 409', async ({
    request,
    page,
    evidence,
  }) => {
    test.skip(!sqlAvailable(), SQL_SKIP_REASON);
    const { eq, today, day } = ctx;
    const student = await newStudent(request, runId, 'ca6');
    const id = insertLoan({
      equipmentId: eq.FREE.id, quantity: 3, status: 'APROBADO', start: today, end: day(1),
      approvedAt: `${today} 08:00:00`, pickupDeadline: EXPIRED(today), studentEmail: student.email,
    });
    await runJob(request, 'pickup-expiration');
    const manager = await managerToken(request);
    expect((await getLoan(request, manager, id)).status).toBe('RECHAZADO');
    expect(await availableUnits(request, manager, eq.FREE, today, day(1))).toBe(3);

    const token = await apiLogin(request, student, student.password);
    const again = await request.post('/api/loans', {
      headers: bearer(token),
      data: { startDate: today, endDate: day(1), items: [{ equipmentId: eq.FREE.id, quantity: 3 }] },
    });
    expect(again.status(), await again.text()).toBe(201);

    const delivery = await request.post(`/api/loans/${id}/delivery`, { headers: bearer(manager) });
    expect(delivery.status()).toBe(409);
    expect((await problem(delivery)).code).toBe('LOAN_NOT_APPROVED');
    expect((await getLoan(request, manager, id)).status).toBe('RECHAZADO');

    await loginAs(page, request, student, student.password);
    const mine = new MyRequestsPage(page);
    await mine.open();
    await expect(mine.statusChip(id)).toHaveAttribute('data-status', 'RECHAZADO');
    await expect(mine.statusChip(((await again.json()) as { id: number }).id)).toHaveAttribute('data-status', 'SOLICITADO');
    await evidence('unidades-libres-y-nueva-solicitud');
  });
});
