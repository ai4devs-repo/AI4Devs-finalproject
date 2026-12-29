import { type APIRequestContext, type Page } from '@playwright/test';

import { test, expect } from '../support/evidence';
import { DEMO_ACCOUNTS, seedPassword } from '../support/accounts';
import { apiLogin, bearer, getEquipment } from '../support/api';
import {
  type Context,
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
} from '../support/loan-flow';
import { SQL_SKIP_REASON, insertLoan, sqlAvailable } from '../support/sql';
import { InventoryPage } from '../pages/inventory.page';
import { ReturnsPage } from '../pages/returns.page';
import { SearchPage } from '../pages/search.page';

test.use({ funcionalidad: 'devolucion-con-danos' });

// PLAB-22 (HU-05d): una devolución con unidades DANADO o PERDIDO resta esas unidades del total del equipo, exige la
// observación, avisa de los APROBADO que quedan sin cubrir y, con total 0, el equipo se muestra "No disponible".
// Equipos y estudiantes propios de la ejecución; el préstamo se solicita, aprueba y entrega por la API real (encargado2)
// y el navegador usa encargado1 (una sola sesión por cuenta). Nada se borra (A-7).
const runId = Date.now().toString(36);
let ctx: Context;

const totalOf = async (request: APIRequestContext, token: string, id: number): Promise<number> => (await getEquipment(request, token, id)).totalUnits;

async function openReturns(page: Page, request: APIRequestContext): Promise<ReturnsPage> {
  await loginAs(page, request, DEMO_ACCOUNTS.encargado1, seedPassword());
  const returns = new ReturnsPage(page);
  await returns.open();
  return returns;
}

test.describe('PLAB-22 Devolución con daños o pérdidas', () => {
  test.beforeAll(async ({ request }) => {
    ctx = await setupContext(request, runId, { DMG: 5, MIX: 5, NOTE: 5, ZERO: 2, AFF: 4, EXP: 4, STU: 3, WRN: 3 });
  });

  test('CA1 - Devolver 2 unidades DAÑADAS con observación: el total baja de 5 a 3 y quedan 3 disponibles @smoke', async ({ page, request, evidence }) => {
    const { eq, day, today } = ctx;
    const { loan, manager } = await deliveredLoan(request, ctx, 'ca1', [{ equipmentId: eq.DMG.id, quantity: 2 }]);
    const returns = await openReturns(page, request);
    await returns.reveal(loan.id);
    await returns.start(loan.id).click();
    await returns.fill(loan.id, eq.DMG.id, { good: 0, damaged: 2, notesDamaged: 'Pantalla rota' });
    await evidence('formulario-con-2-unidades-danadas');
    await returns.review(loan.id).click();
    await expect(returns.summary(loan.id)).toContainText('2 dañadas');
    await expect(returns.inventoryWarning(loan.id)).toContainText('Las unidades dañadas o perdidas se restan del inventario');
    await evidence('confirmacion-con-aviso-de-inventario');

    const response = await returns.confirmAndWait(loan.id);
    expect(response.status(), await response.text()).toBe(200);
    expect(JSON.parse(response.request().postData() ?? '{}')).toEqual({
      items: [{ equipmentId: eq.DMG.id, lines: [{ condition: 'DANADO', quantity: 2, notes: 'Pantalla rota' }] }],
    });
    await expect(returns.status(loan.id)).toHaveAttribute('data-status', 'DEVUELTO');
    await expect(returns.done(loan.id)).toContainText('Préstamo devuelto');
    await expect(returns.affected(loan.id)).toHaveCount(0);

    const saved = await getLoan(request, manager, loan.id);
    expect(saved.status).toBe('DEVUELTO');
    expect(saved.items[0].returns).toEqual([{ condition: 'DANADO', quantity: 2, notes: 'Pantalla rota' }]);
    expect(await totalOf(request, manager, eq.DMG.id)).toBe(3);
    expect(await availableUnits(request, manager, eq.DMG, today, day(1))).toBe(3);
    await evidence('devuelto-total-3-y-3-disponibles');
  });

  test('CA2 - Devolución mixta (1 en buen estado y 1 PERDIDA): el total baja de 5 a 4 y quedan 4 disponibles', async ({ page, request, evidence }) => {
    const { eq, day, today } = ctx;
    const { loan, manager } = await deliveredLoan(request, ctx, 'ca2', [{ equipmentId: eq.MIX.id, quantity: 2 }]);
    const returns = await openReturns(page, request);
    await returns.reveal(loan.id);
    await returns.start(loan.id).click();
    await returns.fill(loan.id, eq.MIX.id, { good: 1, lost: 1, notesLost: 'No apareció al contar' });
    await returns.review(loan.id).click();
    await expect(returns.summary(loan.id)).toContainText('1 en buen estado');
    await expect(returns.summary(loan.id)).toContainText('1 perdidas');
    await evidence('confirmacion-mixta');
    const response = await returns.confirmAndWait(loan.id);
    expect(response.status()).toBe(200);
    expect(JSON.parse(response.request().postData() ?? '{}')).toEqual({
      items: [{ equipmentId: eq.MIX.id, lines: [{ condition: 'BUENO', quantity: 1 }, { condition: 'PERDIDO', quantity: 1, notes: 'No apareció al contar' }] }],
    });
    await expect(returns.status(loan.id)).toHaveAttribute('data-status', 'DEVUELTO');
    expect(await totalOf(request, manager, eq.MIX.id)).toBe(4);
    expect(await availableUnits(request, manager, eq.MIX, today, day(1))).toBe(4);
    expect((await getLoan(request, manager, loan.id)).items[0].returns).toEqual([
      { condition: 'BUENO', quantity: 1, notes: null },
      { condition: 'PERDIDO', quantity: 1, notes: 'No apareció al contar' },
    ]);
    await evidence('devuelto-mixto-total-4');
  });

  test('CA3 - Unidades DAÑADAS o PERDIDAS sin observación: "La observación es obligatoria" y nada cambia', async ({ page, request, evidence }) => {
    const { eq } = ctx;
    const { loan, manager } = await deliveredLoan(request, ctx, 'ca3', [{ equipmentId: eq.NOTE.id, quantity: 2 }]);
    const returns = await openReturns(page, request);
    await returns.reveal(loan.id);
    const posts: string[] = [];
    page.on('request', (r) => {
      if (r.method() === 'POST' && r.url().endsWith('/return')) posts.push(r.url());
    });
    await returns.start(loan.id).click();
    await returns.fill(loan.id, eq.NOTE.id, { good: 0, damaged: 1, lost: 1 });
    await returns.review(loan.id).click();
    await expect(returns.notesDamagedError(loan.id, eq.NOTE.id)).toHaveText('La observación es obligatoria');
    await expect(returns.notesLostError(loan.id, eq.NOTE.id)).toHaveText('La observación es obligatoria');
    await expect(returns.prompt(loan.id)).toHaveCount(0);
    await evidence('observacion-obligatoria-en-danadas-y-perdidas');
    expect(posts).toEqual([]);

    // El backend responde igual si se omite la validación de pantalla.
    for (const condition of ['DANADO', 'PERDIDO']) {
      const response = await returnApi(request, manager, loan.id, [{ equipmentId: eq.NOTE.id, lines: [{ condition, quantity: 2 }] }]);
      expect(response.status(), condition).toBe(400);
      const body = await problem(response);
      expect(body.code).toBe('VALIDATION_ERROR');
      expect(body.errors).toEqual([{ field: 'items[0].lines[0].notes', message: 'La observación es obligatoria' }]);
    }
    expect((await getLoan(request, manager, loan.id)).status).toBe('ENTREGADO');
    expect(await totalOf(request, manager, eq.NOTE.id)).toBe(5);
    await expect(returns.status(loan.id)).toHaveAttribute('data-status', 'ENTREGADO');
    await evidence('el-prestamo-sigue-entregado-y-el-total-no-cambia');
  });

  test('CA4 - Si el total llega a 0 el equipo aparece "No disponible" en el catálogo y en el inventario', async ({ page, request, evidence }) => {
    const { eq, day, today } = ctx;
    const { loan, manager } = await deliveredLoan(request, ctx, 'ca4', [{ equipmentId: eq.ZERO.id, quantity: 2 }]);
    const returns = await openReturns(page, request);
    await returns.reveal(loan.id);
    await returns.start(loan.id).click();
    await returns.fill(loan.id, eq.ZERO.id, { good: 0, damaged: 1, notesDamaged: 'Golpeado', lost: 1, notesLost: 'Extraviado' });
    await returns.review(loan.id).click();
    const response = await returns.confirmAndWait(loan.id);
    expect(response.status(), await response.text()).toBe(200);
    await expect(returns.status(loan.id)).toHaveAttribute('data-status', 'DEVUELTO');
    expect(await totalOf(request, manager, eq.ZERO.id)).toBe(0);
    expect(await availableUnits(request, manager, eq.ZERO, today, day(1))).toBe(0);

    const search = new SearchPage(page);
    await search.open();
    await expect(search.cards.first()).toBeVisible();
    await search.search({ q: eq.ZERO.name, from: day(1), to: day(2) });
    await search.expectAvailability(eq.ZERO.id, 'unavailable', 'No disponible');
    await evidence('catalogo-no-disponible-con-total-0');

    const inventory = new InventoryPage(page);
    await inventory.open();
    const row = await inventory.findRow(eq.ZERO.inventoryCode);
    await expect(row.getByTestId('inventory-units')).toHaveText('0');
    await expect(row.getByTestId('inventory-status')).toContainText('No disponible');
    await evidence('inventario-no-disponible-con-total-0');
  });

  test('CA5 - Aviso de afectados: un APROBADO que pide más unidades de las que quedan se lista y no se rechaza', async ({ page, request, evidence }) => {
    const { eq, day } = ctx;
    // Equipo de 4 unidades. A (ENTREGADO, 2 uds.) se devuelve perdido; B (APROBADO a futuro) pide 3 > 2 restantes.
    const { loan: delivered, manager } = await deliveredLoan(request, ctx, 'ca5a', [{ equipmentId: eq.AFF.id, quantity: 2 }]);
    const { student: other, loan: pending } = await requestLoan(request, runId, 'ca5b', [{ equipmentId: eq.AFF.id, quantity: 3 }], day(5), day(6));
    const approval = await request.post(`/api/loans/${pending.id}/approval`, { headers: bearer(manager), data: {} });
    expect(approval.status(), await approval.text()).toBe(200);

    const returns = await openReturns(page, request);
    await returns.reveal(delivered.id);
    await returns.start(delivered.id).click();
    await returns.fill(delivered.id, eq.AFF.id, { good: 0, lost: 2, notesLost: 'Robo en el aula' });
    await returns.review(delivered.id).click();
    const response = await returns.confirmAndWait(delivered.id);
    expect(response.status(), await response.text()).toBe(200);
    const body = (await response.json()) as { affectedApprovedLoans: { id: number; requester: string; status: string }[] };
    expect(body.affectedApprovedLoans.map((l) => l.id)).toEqual([pending.id]);

    await expect(returns.affected(delivered.id)).toBeVisible();
    await expect(returns.affectedLoan(pending.id)).toContainText(`Préstamo #${pending.id} de ${other.fullName}`);
    await expect(returns.affectedLoan(pending.id)).toContainText(`${eq.AFF.name} x 3`);
    await expect(returns.affected(delivered.id).getByRole('button')).toHaveCount(0);
    await evidence('aviso-de-prestamos-afectados');

    expect(await totalOf(request, manager, eq.AFF.id)).toBe(2);
    expect((await getLoan(request, manager, pending.id)).status).toBe('APROBADO');
  });

  test('CA6 - Un APROBADO con el plazo de recogida vencido no se lista como afectado', async ({ request, page, evidence }) => {
    test.skip(!sqlAvailable(), SQL_SKIP_REASON);
    const { eq, today, day } = ctx;
    const { loan: delivered, manager } = await deliveredLoan(request, ctx, 'ca6a', [{ equipmentId: eq.EXP.id, quantity: 2 }]);
    const stale = await newStudent(request, runId, 'ca6b');
    const staleId = insertLoan({
      equipmentId: eq.EXP.id, quantity: 3, status: 'APROBADO', start: today, end: day(1),
      approvedAt: `${today} 08:00:00`, pickupDeadline: `${today} 08:30:00`, studentEmail: stale.email,
    });
    const response = await returnApi(request, manager, delivered.id, [
      { equipmentId: eq.EXP.id, lines: [{ condition: 'PERDIDO', quantity: 2, notes: 'Extraviado' }] },
    ]);
    expect(response.status(), await response.text()).toBe(200);
    const body = (await response.json()) as { affectedApprovedLoans: { id: number }[] };
    expect(body.affectedApprovedLoans.map((l) => l.id)).not.toContain(staleId);
    expect(body.affectedApprovedLoans).toEqual([]);
    expect(await totalOf(request, manager, eq.EXP.id)).toBe(2);

    await loginAs(page, request, DEMO_ACCOUNTS.encargado1, seedPassword());
    await expect(page).toHaveURL(/\/catalog$/);
    await evidence('respuesta-sin-afectados-por-plazo-vencido');
  });

  test('CA7 - Un ESTUDIANTE no puede registrar devoluciones con daños: 403 "Acceso denegado" y el total no cambia', async ({ page, request, evidence }) => {
    const { eq } = ctx;
    const { loan, manager } = await deliveredLoan(request, ctx, 'ca7', [{ equipmentId: eq.STU.id, quantity: 1 }]);
    const stranger = await newStudent(request, runId, 'ca7x');
    const token = await apiLogin(request, stranger, stranger.password);
    const response = await returnApi(request, token, loan.id, [{ equipmentId: eq.STU.id, lines: [{ condition: 'DANADO', quantity: 1, notes: 'Roto' }] }]);
    expect(response.status()).toBe(403);
    expect(await problem(response)).toMatchObject({ code: 'ACCESS_DENIED', detail: 'Acceso denegado' });
    expect((await getLoan(request, manager, loan.id)).status).toBe('ENTREGADO');
    expect(await totalOf(request, manager, eq.STU.id)).toBe(3);
    await loginAs(page, request, stranger, stranger.password);
    await page.goto('/loans/returns');
    await expect(page).toHaveURL(/\/access-denied$/);
    await evidence('estudiante-sin-acceso-a-devoluciones');
  });

  test('CA8 - Devolución sin daños no muestra aviso de afectados y los desperfectos no restan unidades', async ({ page, request, evidence }) => {
    const { eq } = ctx;
    const { loan, manager } = await deliveredLoan(request, ctx, 'ca8', [{ equipmentId: eq.WRN.id, quantity: 2 }]);
    const returns = await openReturns(page, request);
    await returns.reveal(loan.id);
    await returns.start(loan.id).click();
    await returns.fill(loan.id, eq.WRN.id, { good: 1, defective: 1, notes: 'Rayón' });
    await returns.review(loan.id).click();
    await expect(returns.inventoryWarning(loan.id)).toHaveCount(0);
    await evidence('sin-aviso-de-inventario-con-desperfectos');
    const response = await returns.confirmAndWait(loan.id);
    expect(response.status()).toBe(200);
    expect(((await response.json()) as { affectedApprovedLoans: unknown[] }).affectedApprovedLoans).toEqual([]);
    await expect(returns.affected(loan.id)).toHaveCount(0);
    expect(await totalOf(request, manager, eq.WRN.id)).toBe(3);
    await evidence('total-intacto-con-desperfectos');
  });
});
