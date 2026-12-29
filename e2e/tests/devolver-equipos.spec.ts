import { type APIRequestContext, type Page } from '@playwright/test';

import { test, expect } from '../support/evidence';
import { DEMO_ACCOUNTS, seedPassword } from '../support/accounts';
import { apiLogin, bearer } from '../support/api';
import {
  type Context,
  adminToken,
  availableUnits,
  deliveredLoan,
  getLoan,
  loginAs,
  managerToken,
  newStudent,
  problem,
  requestLoan,
  returnApi,
  setupContext,
  shortDate,
} from '../support/loan-flow';
import { expectNoHorizontalScroll } from '../support/responsive';
import { SQL_SKIP_REASON, insertLoan, sqlAvailable } from '../support/sql';
import { AppShell } from '../pages/app-shell.page';
import { MyRequestsPage } from '../pages/my-requests.page';
import { ReturnsPage } from '../pages/returns.page';
import { SearchPage } from '../pages/search.page';

test.use({ funcionalidad: 'devolver-equipos' });

// HU-05c (PLAB-21; PLAB-79 backend, PLAB-80 frontend, PLAB-81 pruebas). Cada ejecución crea sus equipos E2E-<marca>-... (ADMIN,
// por la API) y un estudiante nuevo por préstamo (registro por la API); el préstamo se solicita, aprueba y entrega por la API real
// (encargado2). El navegador usa encargado1 (una sola sesión por cuenta). Los VENCIDO y los ENTREGADO con fecha fin pasada se
// siembran por SQL en el stack desechable (la API no los alcanza sin reloj). Nada se borra (A-7). Las fechas salen del reloj del BACKEND.
const runId = Date.now().toString(36);

let ctx: Context;

const returnBody = (equipmentId: number, lines: object[]): object => ({ items: [{ equipmentId, lines }] });

/** Encargado1 en el navegador -> pantalla "Devoluciones". */
async function openReturns(page: Page, request: APIRequestContext): Promise<ReturnsPage> {
  await loginAs(page, request, DEMO_ACCOUNTS.encargado1, seedPassword());
  const returns = new ReturnsPage(page);
  await returns.open();
  return returns;
}

/** Registrar devolución -> unidades -> Continuar -> (resumen) lista para confirmar. */
async function prepare(returns: ReturnsPage, id: number, equipmentId: number, units: { good: number; defective?: number; notes?: string }): Promise<void> {
  await returns.start(id).click();
  await expect(returns.form(id)).toBeVisible();
  await returns.fill(id, equipmentId, units);
  await returns.review(id).click();
}

test.describe('HU-05c Registrar la devolución', () => {
  test.beforeAll(async ({ request }) => {
    ctx = await setupContext(request, runId, {
      MAIN: 5, DEFECT: 5, NOTES: 5, SUM: 5, NOTDEL: 3, STALE: 3, OVERDUE: 5, LATE: 5, RACE: 3, VIEW: 5, BAD: 3, ADM: 3, RESP: 3, CONTRACT: 3,
    });
  });

  test('CA1 - Devolución en buen estado: pasa a DEVUELTO con fecha, hora y encargado, y las 5 unidades quedan disponibles @smoke', async ({
    page,
    request,
    evidence,
  }) => {
    const { eq, day, today } = ctx;
    const { student, loan, manager } = await deliveredLoan(request, ctx, 'ca1', [{ equipmentId: eq.MAIN.id, quantity: 2 }]);
    expect(await availableUnits(request, manager, eq.MAIN, today, day(1))).toBe(3);

    const returns = await openReturns(page, request);
    await returns.reveal(loan.id);
    await expect(returns.title).toHaveText('Devoluciones');
    await expect(returns.requester(loan.id)).toContainText(student.fullName);
    await expect(returns.item(loan.id, eq.MAIN.id)).toContainText(`${eq.MAIN.name} x 2`);
    await expect(returns.status(loan.id)).toHaveAttribute('data-status', 'ENTREGADO');
    await evidence('lista-con-el-prestamo-entregado');

    await returns.start(loan.id).click();
    await expect(returns.good(loan.id, eq.MAIN.id)).toHaveValue('2');
    await expect(returns.defective(loan.id, eq.MAIN.id)).toHaveValue('0');
    await evidence('formulario-con-las-2-unidades-en-buen-estado');
    await returns.review(loan.id).click();
    await expect(returns.prompt(loan.id)).toContainText(`¿Registrar la devolución del préstamo #${loan.id} de ${student.fullName}?`);
    await expect(returns.summary(loan.id)).toContainText('2 en buen estado, 0 con desperfectos');
    await evidence('confirmacion-de-la-devolucion');

    const response = await returns.confirmAndWait(loan.id);
    expect(response.status()).toBe(200);
    // Contrato real: solicitud con líneas por condición (sin líneas en cero) y respuesta { loan, affectedApprovedLoans: [] }.
    expect(JSON.parse(response.request().postData() ?? '{}')).toEqual(returnBody(eq.MAIN.id, [{ condition: 'BUENO', quantity: 2 }]));
    const body = (await response.json()) as { loan: { status: string; returnedAt: string; statusHistory: { toStatus: string; changedBy: string | null }[]; items: { returns: unknown[] }[] }; affectedApprovedLoans: unknown[] };
    expect(body.loan.status).toBe('DEVUELTO');
    expect(body.loan.returnedAt).toMatch(/^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}(\.\d+)?-05:00$/);
    expect(body.loan.returnedAt.slice(0, 10)).toBe(today);
    expect(body.loan.statusHistory.at(-1)).toMatchObject({ toStatus: 'DEVUELTO', changedBy: 'Encargado Uno Demo' });
    expect(body.loan.items[0].returns).toEqual([{ condition: 'BUENO', quantity: 2, notes: null }]);
    expect(body.affectedApprovedLoans).toEqual([]);

    await expect(returns.status(loan.id)).toHaveAttribute('data-status', 'DEVUELTO');
    await expect(returns.done(loan.id)).toContainText('Préstamo devuelto');
    await expect(returns.returnedAt(loan.id)).toContainText(shortDate(today));
    await evidence('devuelto-con-fecha-y-hora');

    // Recargar: ya no figura entre los pendientes; las 5 unidades están disponibles.
    await returns.refresh();
    await expect(returns.row(loan.id)).toHaveCount(0);
    expect(await availableUnits(request, manager, eq.MAIN, today, day(1))).toBe(5);
    const saved = await getLoan(request, manager, loan.id);
    expect(saved).toMatchObject({ status: 'DEVUELTO', returnedAt: body.loan.returnedAt });
    await evidence('ya-no-aparece-entre-los-pendientes-y-quedan-5-unidades');
  });

  test('CA2 - Unidades con desperfectos: 1 BUENO y 1 CON_DESPERFECTOS con observación pasa a DEVUELTO y quedan las 5 unidades', async ({
    page,
    request,
    evidence,
  }) => {
    const { eq, day, today } = ctx;
    const { loan, manager } = await deliveredLoan(request, ctx, 'ca2', [{ equipmentId: eq.DEFECT.id, quantity: 2 }]);
    const returns = await openReturns(page, request);
    await returns.reveal(loan.id);
    await prepare(returns, loan.id, eq.DEFECT.id, { good: 1, defective: 1, notes: 'Rayón en la carcasa' });
    await expect(returns.summary(loan.id)).toContainText('1 en buen estado, 1 con desperfectos');
    await evidence('formulario-con-1-bueno-y-1-con-desperfectos');

    const response = await returns.confirmAndWait(loan.id);
    expect(response.status()).toBe(200);
    expect(JSON.parse(response.request().postData() ?? '{}')).toEqual(
      returnBody(eq.DEFECT.id, [
        { condition: 'BUENO', quantity: 1 },
        { condition: 'CON_DESPERFECTOS', quantity: 1, notes: 'Rayón en la carcasa' },
      ]),
    );
    await expect(returns.status(loan.id)).toHaveAttribute('data-status', 'DEVUELTO');
    await expect(returns.done(loan.id)).toContainText('Préstamo devuelto');
    const saved = await getLoan(request, manager, loan.id);
    expect(saved.status).toBe('DEVUELTO');
    expect(saved.items[0].returns).toEqual([
      { condition: 'BUENO', quantity: 1, notes: null },
      { condition: 'CON_DESPERFECTOS', quantity: 1, notes: 'Rayón en la carcasa' },
    ]);
    expect(await availableUnits(request, manager, eq.DEFECT, today, day(1))).toBe(5);
    await evidence('devuelto-con-desperfectos-y-5-unidades-disponibles');
  });

  test('CA3 - CON_DESPERFECTOS sin observación: "La observación es obligatoria" y el estado no cambia', async ({ page, request, evidence }) => {
    const { eq } = ctx;
    const { loan, manager } = await deliveredLoan(request, ctx, 'ca3', [{ equipmentId: eq.NOTES.id, quantity: 2 }]);
    const returns = await openReturns(page, request);
    await returns.reveal(loan.id);
    const posts: string[] = [];
    page.on('request', (r) => {
      if (r.method() === 'POST' && r.url().endsWith('/return')) posts.push(r.url());
    });

    await returns.start(loan.id).click();
    await returns.fill(loan.id, eq.NOTES.id, { good: 1, defective: 1 });
    await returns.review(loan.id).click();
    await expect(returns.notesError(loan.id, eq.NOTES.id)).toHaveText('La observación es obligatoria');
    await expect(returns.prompt(loan.id)).toHaveCount(0);
    await evidence('observacion-obligatoria-en-pantalla');

    // Una observación solo con espacios tampoco vale.
    await returns.notes(loan.id, eq.NOTES.id).fill('   ');
    await returns.review(loan.id).click();
    await expect(returns.notesError(loan.id, eq.NOTES.id)).toHaveText('La observación es obligatoria');
    expect(posts).toEqual([]);
    expect((await getLoan(request, manager, loan.id)).status).toBe('ENTREGADO');
    await expect(returns.status(loan.id)).toHaveAttribute('data-status', 'ENTREGADO');

    // El backend responde lo mismo si se omite la validación de pantalla.
    for (const notes of [undefined, '   ']) {
      const line = notes === undefined ? { condition: 'CON_DESPERFECTOS', quantity: 1 } : { condition: 'CON_DESPERFECTOS', quantity: 1, notes };
      const response = await returnApi(request, manager, loan.id, [{ equipmentId: eq.NOTES.id, lines: [{ condition: 'BUENO', quantity: 1 }, line] }]);
      expect(response.status()).toBe(400);
      const body = await problem(response);
      expect(body.code).toBe('VALIDATION_ERROR');
      expect(body.errors).toEqual([{ field: 'items[0].lines[1].notes', message: 'La observación es obligatoria' }]);
    }
    expect((await getLoan(request, manager, loan.id)).status).toBe('ENTREGADO');
    await evidence('el-prestamo-sigue-entregado');
  });

  test('CA3b - Cantidades que no suman: "Las unidades indicadas no coinciden con las prestadas" y el estado no cambia', async ({
    page,
    request,
    evidence,
  }) => {
    const { eq } = ctx;
    const { loan, manager } = await deliveredLoan(request, ctx, 'ca3b', [{ equipmentId: eq.SUM.id, quantity: 2 }]);
    const returns = await openReturns(page, request);
    await returns.reveal(loan.id);
    const posts: string[] = [];
    page.on('request', (r) => {
      if (r.method() === 'POST' && r.url().endsWith('/return')) posts.push(r.url());
    });

    await returns.start(loan.id).click();
    await returns.fill(loan.id, eq.SUM.id, { good: 1, defective: 0 });
    await returns.review(loan.id).click();
    await expect(returns.sumError(loan.id, eq.SUM.id)).toContainText('Las unidades indicadas no coinciden con las prestadas');
    await expect(returns.sumError(loan.id, eq.SUM.id)).toContainText('deben sumar 2, llevas 1');
    await expect(returns.prompt(loan.id)).toHaveCount(0);
    await evidence('suma-menor-que-las-prestadas');

    await returns.fill(loan.id, eq.SUM.id, { good: 2, defective: 1, notes: 'Exceso' });
    await returns.review(loan.id).click();
    await expect(returns.sumError(loan.id, eq.SUM.id)).toContainText('deben sumar 2, llevas 3');
    await evidence('suma-mayor-que-las-prestadas');
    expect(posts).toEqual([]);

    // Backend: mismo mensaje y código, por defecto y por exceso; el préstamo sigue ENTREGADO y sin líneas registradas.
    for (const quantity of [1, 3]) {
      const response = await returnApi(request, manager, loan.id, [{ equipmentId: eq.SUM.id, lines: [{ condition: 'BUENO', quantity }] }]);
      expect(response.status()).toBe(400);
      expect(await problem(response)).toMatchObject({ code: 'RETURN_QUANTITIES_MISMATCH', detail: 'Las unidades indicadas no coinciden con las prestadas' });
    }
    const saved = await getLoan(request, manager, loan.id);
    expect(saved.status).toBe('ENTREGADO');
    expect(saved.items[0].returns).toEqual([]);
    await expect(returns.status(loan.id)).toHaveAttribute('data-status', 'ENTREGADO');
    await evidence('el-prestamo-sigue-entregado');
  });

  test('CA4 - Préstamo no entregado: "El préstamo no ha sido entregado" (409), no se lista para devolver y el estado no cambia', async ({
    page,
    request,
    evidence,
  }) => {
    const { eq } = ctx;
    const { loan: requested } = await requestLoan(request, runId, 'ca4', [{ equipmentId: eq.NOTDEL.id, quantity: 1 }], ctx.day(0), ctx.day(1));
    const manager = await managerToken(request);
    const approval = await request.post(`/api/loans/${requested.id}/approval`, { headers: bearer(manager), data: {} });
    expect(approval.status()).toBe(200);
    const lines = [{ condition: 'BUENO', quantity: 1 }];

    const response = await returnApi(request, manager, requested.id, [{ equipmentId: eq.NOTDEL.id, lines }]);
    expect(response.status()).toBe(409);
    expect(await problem(response)).toMatchObject({ code: 'LOAN_NOT_DELIVERED', detail: 'El préstamo no ha sido entregado' });
    expect((await getLoan(request, manager, requested.id)).status).toBe('APROBADO');

    // También un SOLICITADO (aún sin aprobar).
    const other = await requestLoan(request, runId, 'ca4b', [{ equipmentId: eq.NOTDEL.id, quantity: 1 }], ctx.day(1), ctx.day(1));
    const second = await returnApi(request, manager, other.loan.id, [{ equipmentId: eq.NOTDEL.id, lines }]);
    expect(second.status()).toBe(409);
    expect((await problem(second)).code).toBe('LOAN_NOT_DELIVERED');
    expect((await getLoan(request, manager, other.loan.id)).status).toBe('SOLICITADO');

    // La pantalla no lo ofrece ni entre los entregados ni entre los vencidos.
    const returns = await openReturns(page, request);
    await expect(returns.page).toBeVisible();
    await expect(returns.row(requested.id)).toHaveCount(0);
    await returns.filterBy('VENCIDO');
    await expect(returns.row(requested.id)).toHaveCount(0);
    await expect(returns.start(requested.id)).toHaveCount(0);
    await evidence('el-aprobado-no-se-ofrece-para-devolver-y-la-api-lo-rechaza');
  });

  test('CA4b - Lista desactualizada: si otro encargado ya devolvió, la pantalla avisa "El préstamo no ha sido entregado" y permite actualizar', async ({
    page,
    request,
    evidence,
  }) => {
    const { eq } = ctx;
    const { loan, manager } = await deliveredLoan(request, ctx, 'ca4c', [{ equipmentId: eq.STALE.id, quantity: 2 }]);
    const returns = await openReturns(page, request);
    await returns.reveal(loan.id);
    await prepare(returns, loan.id, eq.STALE.id, { good: 2 });
    await expect(returns.prompt(loan.id)).toBeVisible();
    await evidence('encargado-1-listo-para-confirmar');

    // El encargado2 devuelve primero por la API; la pantalla del encargado1 sigue mostrando el ENTREGADO.
    const first = await returnApi(request, manager, loan.id, [{ equipmentId: eq.STALE.id, lines: [{ condition: 'BUENO', quantity: 2 }] }]);
    expect(first.status()).toBe(200);
    const response = await returns.confirmAndWait(loan.id);
    expect(response.status()).toBe(409);
    expect(['LOAN_NOT_DELIVERED', 'CONCURRENT_MODIFICATION']).toContain((await problem(response)).code);
    await expect(returns.error(loan.id)).toContainText('El préstamo no ha sido entregado');
    await expect(returns.refreshRow(loan.id)).toBeVisible();
    await expect(returns.status(loan.id)).toHaveAttribute('data-status', 'ENTREGADO');
    await evidence('segunda-devolucion-rechazada-con-aviso');

    await returns.refreshRow(loan.id).click();
    await expect(returns.row(loan.id)).toHaveCount(0);
    expect((await getLoan(request, manager, loan.id)).statusHistory.filter((h) => h.toStatus === 'DEVUELTO')).toHaveLength(1);
    await evidence('lista-actualizada-sin-el-prestamo-devuelto');
  });

  test('CA5 - Préstamo VENCIDO: se filtra, se devuelve con las 2 unidades BUENO, pasa a DEVUELTO y deja de retener unidades', async ({
    page,
    request,
    evidence,
  }) => {
    test.skip(!sqlAvailable(), SQL_SKIP_REASON);
    const { eq, day, today } = ctx;
    const student = await newStudent(request, runId, 'ca5');
    const id = insertLoan({ equipmentId: eq.OVERDUE.id, quantity: 2, status: 'VENCIDO', start: day(-3), end: day(-2), studentEmail: student.email });
    const manager = await managerToken(request);
    expect(await availableUnits(request, manager, eq.OVERDUE, day(1), day(3))).toBe(3);

    const returns = await openReturns(page, request);
    await returns.filterBy('VENCIDO');
    await returns.reveal(id);
    await expect(returns.status(id)).toHaveAttribute('data-status', 'VENCIDO');
    await expect(returns.endDate(id)).toContainText(shortDate(day(-2)));
    await evidence('lista-de-vencidos-con-el-prestamo');

    await prepare(returns, id, eq.OVERDUE.id, { good: 2 });
    const response = await returns.confirmAndWait(id);
    expect(response.status()).toBe(200);
    expect(((await response.json()) as { loan: { status: string; returnedAt: string } }).loan).toMatchObject({ status: 'DEVUELTO' });
    await expect(returns.status(id)).toHaveAttribute('data-status', 'DEVUELTO');
    await expect(returns.returnedAt(id)).toContainText(shortDate(today));
    await evidence('vencido-devuelto');

    const saved = await getLoan(request, manager, id);
    expect(saved.status).toBe('DEVUELTO');
    expect(saved.items[0].returns).toEqual([{ condition: 'BUENO', quantity: 2, notes: null }]);
    expect(await availableUnits(request, manager, eq.OVERDUE, day(1), day(3))).toBe(5);
    await returns.refresh();
    await expect(returns.row(id)).toHaveCount(0);
    await evidence('deja-de-retener-unidades');
  });

  test('CA5a - La devolución libera la retención: con fecha fin pasada, la disponibilidad futura pasa de 3 a 5 unidades en el catálogo', async ({
    page,
    request,
    evidence,
  }) => {
    test.skip(!sqlAvailable(), SQL_SKIP_REASON);
    const { eq, day } = ctx;
    const student = await newStudent(request, runId, 'ca5a');
    // Escenario 5: ENTREGADO de 2 unidades con fecha fin pasada, sin devolver.
    const id = insertLoan({ equipmentId: eq.LATE.id, quantity: 2, status: 'ENTREGADO', start: day(-3), end: day(-2), studentEmail: student.email });
    await loginAs(page, request, DEMO_ACCOUNTS.encargado1, seedPassword());
    const search = new SearchPage(page);
    await search.open();
    await expect(search.cards.first()).toBeVisible();
    await search.search({ q: eq.LATE.name, from: day(1), to: day(3) });
    await search.expectAvailability(eq.LATE.id, 'available', '3 unidades disponibles');
    await evidence('antes-de-devolver-3-unidades-disponibles');

    const returns = new ReturnsPage(page);
    await returns.open();
    await returns.reveal(id);
    await expect(returns.status(id)).toHaveAttribute('data-status', 'ENTREGADO');
    await expect(returns.endDate(id)).toContainText(shortDate(day(-2)));
    await prepare(returns, id, eq.LATE.id, { good: 2 });
    const response = await returns.confirmAndWait(id);
    expect(response.status()).toBe(200);
    await expect(returns.status(id)).toHaveAttribute('data-status', 'DEVUELTO');
    await evidence('devuelto-con-fecha-fin-pasada');

    await search.open();
    await expect(search.cards.first()).toBeVisible();
    await search.search({ q: eq.LATE.name, from: day(1), to: day(3) });
    await search.expectAvailability(eq.LATE.id, 'available', '5 unidades disponibles');
    await evidence('despues-de-devolver-5-unidades-disponibles');
  });

  test('CA6 - ESTUDIANTE sin acceso: sin enlace, la ruta lleva a "Acceso denegado" y la API responde 403 "Acceso denegado"', async ({
    page,
    request,
    evidence,
  }) => {
    const { eq } = ctx;
    const { loan, manager } = await deliveredLoan(request, ctx, 'ca6', [{ equipmentId: eq.VIEW.id, quantity: 1 }]);
    const lines = [{ condition: 'BUENO', quantity: 1 }];
    // El propio titular tampoco puede devolver.
    const owner = await newStudent(request, runId, 'ca6x');
    const ownerToken = await apiLogin(request, owner, owner.password);
    const forbidden = await returnApi(request, ownerToken, loan.id, [{ equipmentId: eq.VIEW.id, lines }]);
    expect(forbidden.status()).toBe(403);
    expect(await problem(forbidden)).toMatchObject({ code: 'ACCESS_DENIED', detail: 'Acceso denegado' });
    expect((await getLoan(request, manager, loan.id)).status).toBe('ENTREGADO');

    const student = await newStudent(request, runId, 'ca6web');
    await loginAs(page, request, student, student.password);
    const shell = new AppShell(page);
    const returns = new ReturnsPage(page);
    await expect(shell.userRole).toHaveText('ESTUDIANTE');
    await expect(returns.navLink()).toHaveCount(0);
    await evidence('estudiante-sin-enlace-de-devoluciones');
    await page.goto('/loans/returns');
    await expect(page).toHaveURL(/\/access-denied$/);
    await expect(shell.accessDeniedMessage).toHaveText('Acceso denegado');
    await expect(returns.page).toHaveCount(0);
    await evidence('estudiante-acceso-denegado-a-la-pantalla');
  });

  test('CA7 - Doble devolución concurrente: una gana (200), la otra recibe 409 y el préstamo queda DEVUELTO una sola vez', async ({
    page,
    request,
    evidence,
  }) => {
    const { eq } = ctx;
    const { loan } = await deliveredLoan(request, ctx, 'ca7', [{ equipmentId: eq.RACE.id, quantity: 2 }]);
    const [manager, admin] = await Promise.all([managerToken(request), adminToken(request)]);
    const body = [{ equipmentId: eq.RACE.id, lines: [{ condition: 'BUENO', quantity: 2 }] }];
    const results = await Promise.all([returnApi(request, manager, loan.id, body), returnApi(request, admin, loan.id, body)]);
    expect(results.map((r) => r.status()).sort()).toEqual([200, 409]);
    const loser = results.find((r) => r.status() === 409);
    expect(['LOAN_NOT_DELIVERED', 'CONCURRENT_MODIFICATION']).toContain((await problem(loser!)).code);
    const saved = await getLoan(request, admin, loan.id);
    expect(saved.status).toBe('DEVUELTO');
    expect(saved.statusHistory.filter((h) => h.toStatus === 'DEVUELTO')).toHaveLength(1);
    expect(saved.items[0].returns).toEqual([{ condition: 'BUENO', quantity: 2, notes: null }]);

    const returns = await openReturns(page, request);
    await expect(returns.page).toBeVisible();
    await expect(returns.row(loan.id)).toHaveCount(0);
    await evidence('tras-la-carrera-el-prestamo-ya-no-esta-pendiente');
  });

  test('CA8 - Detalle con returns: el estudiante titular ve el resultado por ítem y condición; uno ajeno recibe 404; Mis solicitudes lo muestra DEVUELTO', async ({
    page,
    request,
    evidence,
  }) => {
    const { eq } = ctx;
    const { student, loan, manager } = await deliveredLoan(request, ctx, 'ca8', [{ equipmentId: eq.CONTRACT.id, quantity: 2 }]);
    const done = await returnApi(request, manager, loan.id, [
      { equipmentId: eq.CONTRACT.id, lines: [{ condition: 'BUENO', quantity: 1 }, { condition: 'CON_DESPERFECTOS', quantity: 1, notes: 'Tecla suelta' }] },
    ]);
    expect(done.status()).toBe(200);

    const stranger = await newStudent(request, runId, 'ca8x');
    const strangerToken = await apiLogin(request, stranger, stranger.password);
    const hidden = await request.get(`/api/loans/${loan.id}`, { headers: bearer(strangerToken) });
    expect(hidden.status()).toBe(404);

    const ownToken = await apiLogin(request, student, student.password);
    const own = await getLoan(request, ownToken, loan.id);
    expect(own.status).toBe('DEVUELTO');
    expect(own.returnedAt).toMatch(/-05:00$/);
    expect(own.items[0].returns).toEqual([
      { condition: 'BUENO', quantity: 1, notes: null },
      { condition: 'CON_DESPERFECTOS', quantity: 1, notes: 'Tecla suelta' },
    ]);

    await loginAs(page, request, student, student.password);
    const mine = new MyRequestsPage(page);
    await mine.open();
    await expect(mine.statusChip(loan.id)).toHaveAttribute('data-status', 'DEVUELTO');
    await expect(mine.statusChip(loan.id)).toHaveText('Devuelto');
    await expect(mine.card(loan.id)).toContainText(`${eq.CONTRACT.name} x 2`);
    await evidence('el-estudiante-ve-su-prestamo-devuelto');
  });

  test('CA9 - Condiciones mal escritas ("DAÑADO" con tilde, "bueno", "Perdido") se rechazan con 400 MALFORMED_REQUEST y el préstamo no cambia; la pantalla ofrece dañadas y perdidas (PLAB-22)', async ({
    page,
    request,
    evidence,
  }) => {
    const { eq } = ctx;
    const { loan, manager } = await deliveredLoan(request, ctx, 'ca9', [{ equipmentId: eq.BAD.id, quantity: 1 }]);
    for (const condition of ['DAÑADO', 'bueno', 'Perdido', 'ROTO']) {
      const response = await returnApi(request, manager, loan.id, [{ equipmentId: eq.BAD.id, lines: [{ condition, quantity: 1, notes: 'Pantalla rota' }] }]);
      expect(response.status(), condition).toBe(400);
      expect((await problem(response)).code, condition).toBe('MALFORMED_REQUEST');
    }
    const saved = await getLoan(request, manager, loan.id);
    expect(saved.status).toBe('ENTREGADO');
    expect(saved.items[0].returns).toEqual([]);

    const returns = await openReturns(page, request);
    await returns.reveal(loan.id);
    await expect(returns.status(loan.id)).toHaveAttribute('data-status', 'ENTREGADO');
    // Desde PLAB-22 la pantalla ofrece las cuatro condiciones: buen estado, con desperfectos, dañadas y perdidas.
    await returns.start(loan.id).click();
    const fieldset = returns.fieldset(loan.id, eq.BAD.id);
    await expect(fieldset.getByLabel('Unidades en buen estado')).toBeVisible();
    await expect(fieldset.getByLabel('Unidades con desperfectos')).toBeVisible();
    await expect(fieldset.getByLabel('Unidades dañadas', { exact: true })).toBeVisible();
    await expect(fieldset.getByLabel('Unidades perdidas', { exact: true })).toBeVisible();
    await evidence('la-pantalla-ofrece-las-cuatro-condiciones');
  });

  test('CA10 - ADMIN también registra devoluciones (RN-05c.6)', async ({ page, request, evidence }) => {
    const { eq, day, today } = ctx;
    const { loan, manager } = await deliveredLoan(request, ctx, 'ca10', [{ equipmentId: eq.ADM.id, quantity: 2 }]);
    const admin = await adminToken(request);
    const response = await returnApi(request, admin, loan.id, [{ equipmentId: eq.ADM.id, lines: [{ condition: 'BUENO', quantity: 2 }] }]);
    expect(response.status(), await response.text()).toBe(200);
    const saved = await getLoan(request, manager, loan.id);
    expect(saved.status).toBe('DEVUELTO');
    expect(saved.statusHistory.at(-1)).toMatchObject({ toStatus: 'DEVUELTO', changedBy: 'Administrador Demo' });
    expect(await availableUnits(request, manager, eq.ADM, today, day(1))).toBe(3);

    const returns = await openReturns(page, request);
    await expect(returns.page).toBeVisible();
    await expect(returns.row(loan.id)).toHaveCount(0);
    await evidence('devuelto-por-el-admin-ya-no-esta-pendiente');
  });

  test('CA11 - Contrato del listado: el resumen trae estado, fecha fin e ítems (sin effectiveEndDate) y la pantalla muestra la fecha fin pactada', async ({
    page,
    request,
    evidence,
  }) => {
    const { eq, day } = ctx;
    const { student, loan } = await deliveredLoan(request, ctx, 'ca11', [{ equipmentId: eq.RESP.id, quantity: 2 }], day(0), day(2));
    const returns = await openReturns(page, request);
    const response = await returns.refresh();
    expect(new URL(response.url()).searchParams.get('status')).toBe('ENTREGADO');
    const content = ((await response.json()) as { content: Record<string, unknown>[] }).content;
    const summary = content.find((l) => l.id === loan.id);
    if (summary) {
      expect(summary).toMatchObject({ status: 'ENTREGADO', startDate: day(0), endDate: day(2), requester: student.fullName });
      expect(summary).not.toHaveProperty('effectiveEndDate');
    }
    await returns.reveal(loan.id);
    await expect(returns.endDate(loan.id)).toContainText(shortDate(day(2)));
    await evidence('fila-con-la-fecha-fin-pactada');
  });

  for (const vp of [
    { name: '360', width: 360, height: 800, cards: true },
    { name: '767', width: 767, height: 900, cards: true },
    { name: '768', width: 768, height: 1024, cards: false },
    { name: '1024', width: 1024, height: 768, cards: false },
    { name: '1440', width: 1440, height: 900, cards: false },
  ]) {
    test(`CA12 - Responsive a ${vp.name} px: ${vp.cards ? 'tarjetas' : 'tabla'} sin desplazamiento horizontal, también con el formulario abierto`, async ({
      page,
      request,
      evidence,
    }) => {
      const { eq } = ctx;
      const { loan } = await deliveredLoan(request, ctx, `ca12-${vp.name}`, [{ equipmentId: eq.MAIN.id, quantity: 1 }]);
      const returns = await openReturns(page, request);
      await page.setViewportSize({ width: vp.width, height: vp.height });
      await returns.reveal(loan.id);
      const head = returns.table.locator('thead');
      const rowDisplay = await returns.row(loan.id).evaluate((el) => getComputedStyle(el).display);
      const headBox = await head.boundingBox();
      if (vp.cards) {
        expect(rowDisplay).toBe('block');
        expect(headBox === null || headBox.width <= 1).toBe(true);
      } else {
        expect(rowDisplay).toBe('table-row');
        expect(headBox!.width).toBeGreaterThan(100);
      }
      await expectNoHorizontalScroll(page);
      await evidence(`lista-a-${vp.name}-px`);

      await returns.start(loan.id).click();
      await expect(returns.form(loan.id)).toBeVisible();
      await expectNoHorizontalScroll(page);
      await evidence(`formulario-a-${vp.name}-px`);
      await returns.fill(loan.id, eq.MAIN.id, { good: 0, defective: 1, notes: '' });
      await returns.review(loan.id).click();
      await expect(returns.notesError(loan.id, eq.MAIN.id)).toBeVisible();
      await expectNoHorizontalScroll(page);
      await evidence(`errores-a-${vp.name}-px`);
    });
  }
});
