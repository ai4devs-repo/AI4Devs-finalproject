import { test, expect } from '../support/evidence';
import { DEMO_ACCOUNTS, seedPassword } from '../support/accounts';
import { backendNow, installClock } from '../support/clock';
import { apiLogin } from '../support/api';
import { PASSWORD, availableUnits, getLoan, loginAs, managerToken, requestLoan, setupContext, shortDate, type Context } from '../support/loan-flow';
import { AppShell } from '../pages/app-shell.page';
import { DeliveriesPage } from '../pages/deliveries.page';
import { InboxPage } from '../pages/inbox.page';
import { LoanRequestPage } from '../pages/loan-request.page';
import { LoginPage } from '../pages/login.page';
import { MyRequestsPage } from '../pages/my-requests.page';
import { RegisterPage } from '../pages/register.page';
import { ReturnsPage } from '../pages/returns.page';
import { SearchPage } from '../pages/search.page';

test.use({ funcionalidad: 'ciclo-prestamo' });

// Hito E2E de la Oleada 1 (PLAB-81): ciclo completo con la UI y la API reales, sin datos sembrados por SQL:
// registro -> login -> catálogo -> solicitud -> aprobación -> entrega -> devolución -> el estudiante ve DEVUELTO y la
// disponibilidad se libera. Estudiante y equipos propios de la ejecución; encargado1 en el navegador (una sesión por cuenta).
const runId = Date.now().toString(36);
let ctx: Context;

test.describe('Ciclo de préstamo completo (HU-01a, HU-03, HU-04, HU-05a, HU-05b, HU-05c)', () => {
  test.beforeAll(async ({ request }) => {
    ctx = await setupContext(request, runId, { CICLO: 5, CICLOD: 4 });
  });

  test('CA1 - Del registro a la devolución: el estudiante pide, el encargado aprueba, entrega y recibe, y la disponibilidad se libera @smoke', async ({
    page,
    request,
    evidence,
  }) => {
    const { eq, day, today } = ctx;
    const email = `e2e.${runId}.ciclo@institucion.edu`;
    const fullName = 'Estudiante Ciclo';
    const shell = new AppShell(page);
    await installClock(page, await backendNow(request));

    // 1. Registro y login del estudiante.
    const register = new RegisterPage(page);
    await register.goto();
    await register.fill({ fullName, email, password: PASSWORD });
    expect((await register.submitAndWaitForResponse()).status()).toBe(201);
    await expect(page).toHaveURL(/\/login\?registered=true$/);
    await evidence('estudiante-registrado');
    const login = new LoginPage(page);
    await login.fill(email, PASSWORD);
    expect((await login.submitAndWaitForResponse()).status()).toBe(200);
    await expect(page).toHaveURL(/\/catalog$/);
    await expect(shell.userRole).toHaveText('ESTUDIANTE');
    await evidence('estudiante-con-sesion-iniciada');

    // 2. Catálogo con disponibilidad del rango.
    const search = new SearchPage(page);
    await expect(search.page).toBeVisible();
    await search.open();
    await expect(search.cards.first()).toBeVisible();
    await search.search({ q: eq.CICLO.name, from: today, to: day(1) });
    await search.expectAvailability(eq.CICLO.id, 'available', '5 unidades disponibles');
    await evidence('catalogo-con-5-unidades-disponibles');

    // 3. Solicitud de 2 unidades.
    await search.requestLink(eq.CICLO.id).click();
    const form = new LoanRequestPage(page);
    await expect(form.cartItem(eq.CICLO.id)).toBeVisible();
    await form.quantity(eq.CICLO.id).fill('2');
    await evidence('formulario-con-2-unidades');
    const created = await form.submitAndWait();
    expect(created.status()).toBe(201);
    const loanId = ((await created.json()) as { id: number }).id;
    const mine = new MyRequestsPage(page);
    await expect(mine.statusChip(loanId)).toHaveAttribute('data-status', 'SOLICITADO');
    await evidence('solicitud-en-estado-solicitado');
    await shell.logout();

    // 4. El encargado aprueba desde la bandeja.
    await loginAs(page, request, DEMO_ACCOUNTS.encargado1, seedPassword(), false);
    const inbox = new InboxPage(page);
    await inbox.open();
    await inbox.filter({ from: today, to: today });
    await expect(inbox.card(loanId)).toBeVisible();
    await expect(inbox.requester(loanId)).toContainText(fullName);
    await evidence('bandeja-con-la-solicitud-pendiente');
    expect((await inbox.approve(loanId)).status()).toBe(200);
    await expect(inbox.statusChip(loanId)).toHaveAttribute('data-status', 'APROBADO');
    await evidence('solicitud-aprobada');

    // 5. Entrega.
    const deliveries = new DeliveriesPage(page);
    await deliveries.open();
    await deliveries.reveal(loanId);
    await evidence('pantalla-de-entregas-con-el-aprobado');
    expect((await deliveries.deliver(loanId)).status()).toBe(200);
    await expect(deliveries.status(loanId)).toHaveAttribute('data-status', 'ENTREGADO');
    await expect(deliveries.done(loanId)).toContainText('Préstamo entregado');
    await evidence('prestamo-entregado');

    // Mientras está en manos del estudiante retiene 2 unidades.
    const manager = await managerToken(request);
    expect(await availableUnits(request, manager, eq.CICLO, today, day(1))).toBe(3);

    // 6. Devolución.
    const returns = new ReturnsPage(page);
    await returns.open();
    await returns.reveal(loanId);
    await expect(returns.status(loanId)).toHaveAttribute('data-status', 'ENTREGADO');
    await evidence('pantalla-de-devoluciones-con-el-entregado');
    await returns.start(loanId).click();
    await returns.review(loanId).click();
    await expect(returns.summary(loanId)).toContainText('2 en buen estado, 0 con desperfectos');
    await evidence('confirmacion-de-la-devolucion');
    const returned = await returns.confirmAndWait(loanId);
    expect(returned.status()).toBe(200);
    await expect(returns.status(loanId)).toHaveAttribute('data-status', 'DEVUELTO');
    await expect(returns.returnedAt(loanId)).toContainText(shortDate(today));
    await evidence('prestamo-devuelto');

    const saved = await getLoan(request, manager, loanId);
    expect(saved.status).toBe('DEVUELTO');
    expect(saved.statusHistory.map((h) => h.toStatus)).toEqual(['SOLICITADO', 'APROBADO', 'ENTREGADO', 'DEVUELTO']);
    await shell.logout();

    // 7. El estudiante lo ve DEVUELTO y la disponibilidad se liberó.
    await loginAs(page, request, { email, fullName, role: 'ESTUDIANTE' }, PASSWORD, false);
    await mine.open();
    await expect(mine.statusChip(loanId)).toHaveAttribute('data-status', 'DEVUELTO');
    await expect(mine.statusChip(loanId)).toHaveText('Devuelto');
    await evidence('el-estudiante-ve-su-prestamo-devuelto');
    await search.open();
    await expect(search.cards.first()).toBeVisible();
    await search.search({ q: eq.CICLO.name, from: today, to: day(1) });
    await search.expectAvailability(eq.CICLO.id, 'available', '5 unidades disponibles');
    await evidence('disponibilidad-liberada-5-unidades');
  });

  test('CA2 - Ciclo con desperfectos: la devolución con observación cierra el préstamo y el estudiante ve el resultado por la API', async ({
    page,
    request,
    evidence,
  }) => {
    const { eq, day, today } = ctx;
    const { student, loan } = await requestLoan(request, runId, 'cicloD', [{ equipmentId: eq.CICLOD.id, quantity: 2 }], today, day(1));
    await loginAs(page, request, DEMO_ACCOUNTS.encargado1, seedPassword());
    const inbox = new InboxPage(page);
    await inbox.open();
    await inbox.filter({ from: today, to: today });
    expect((await inbox.approve(loan.id)).status()).toBe(200);
    await evidence('aprobada');
    const deliveries = new DeliveriesPage(page);
    await deliveries.open();
    await deliveries.reveal(loan.id);
    expect((await deliveries.deliver(loan.id)).status()).toBe(200);
    await evidence('entregada');
    const returns = new ReturnsPage(page);
    await returns.open();
    await returns.reveal(loan.id);
    await returns.start(loan.id).click();
    await returns.fill(loan.id, eq.CICLOD.id, { good: 1, defective: 1, notes: 'Cable roto' });
    await returns.review(loan.id).click();
    expect((await returns.confirmAndWait(loan.id)).status()).toBe(200);
    await expect(returns.status(loan.id)).toHaveAttribute('data-status', 'DEVUELTO');
    await evidence('devuelta-con-desperfectos');

    const token = await apiLogin(request, student, student.password);
    const own = await getLoan(request, token, loan.id);
    expect(own.status).toBe('DEVUELTO');
    expect(own.items[0].returns).toEqual([
      { condition: 'BUENO', quantity: 1, notes: null },
      { condition: 'CON_DESPERFECTOS', quantity: 1, notes: 'Cable roto' },
    ]);
    expect(await availableUnits(request, await managerToken(request), eq.CICLOD, today, day(1))).toBe(4);
  });
});
