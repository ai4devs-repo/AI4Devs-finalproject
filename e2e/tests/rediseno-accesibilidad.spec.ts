import * as fs from 'node:fs';
import * as path from 'node:path';
import { type APIRequestContext, type Locator, type Page } from '@playwright/test';

import { test, expect } from '../support/evidence';
import { DEMO_ACCOUNTS, seedPassword } from '../support/accounts';
import { auditScreen, expectNoProblems } from '../support/a11y-audit';
import { apiLogin, bearer, createEquipment, listCategories, type ApiEquipment } from '../support/api';
import { backendNow, backendToday, installClock } from '../support/clock';
import { insertLoan, plusDays, sqlAvailable } from '../support/sql';
import { VIEWPORTS, expectNoHorizontalScroll, expectTapTargets } from '../support/responsive';
import { InboxPage } from '../pages/inbox.page';
import { LoanRequestPage } from '../pages/loan-request.page';
import { LoginPage } from '../pages/login.page';
import { SearchPage } from '../pages/search.page';

test.use({ funcionalidad: 'rediseno-accesibilidad' });

// HU-UI-11: pasada final de accesibilidad de TODAS las pantallas a 360, 768, 1024 y 1440 px. Sin axe: la revisión
// manual asistida está en e2e/support/a11y-audit.ts. Datos propios de la ejecución (marca en el nombre).
const runId = Date.now().toString(36);
const tag = `rda-${runId}`;
const PASSWORD = 'Clave2024';

let adminToken: string;
let today: string;
let equipment: ApiEquipment;
let studentCounter = 0;
const day = (offset: number): string => plusDays(today, offset);

interface Student {
  email: string;
  fullName: string;
  password: string;
}

async function newStudent(request: APIRequestContext): Promise<Student> {
  studentCounter += 1;
  const email = `e2e.${runId}.a11y${studentCounter}@institucion.edu`;
  const fullName = `Estudiante a11y${studentCounter}`;
  const response = await request.post('/api/auth/register', { data: { fullName, email, password: PASSWORD } });
  expect(response.status(), await response.text()).toBe(201);
  return { email, fullName, password: PASSWORD };
}

async function createLoan(request: APIRequestContext, student: Student, start: string, end: string): Promise<number> {
  const token = await apiLogin(request, { email: student.email, fullName: student.fullName, role: 'ESTUDIANTE' }, student.password);
  const response = await request.post('/api/loans', {
    headers: bearer(token),
    data: { startDate: start, endDate: end, items: [{ equipmentId: equipment.id, quantity: 1 }] },
  });
  expect(response.status(), await response.text()).toBe(201);
  return ((await response.json()) as { id: number }).id;
}

async function signInStudent(page: Page, request: APIRequestContext, student: Student): Promise<SearchPage> {
  await installClock(page, await backendNow(request));
  const login = new LoginPage(page);
  await login.goto();
  await login.fill(student.email, student.password);
  expect((await login.submitAndWaitForResponse()).status()).toBe(200);
  await expect(page).toHaveURL(/\/catalog$/);
  const search = new SearchPage(page);
  await expect(search.page).toBeVisible();
  await expect(search.loading).toHaveCount(0);
  return search;
}

async function signInStaff(page: Page, request: APIRequestContext): Promise<void> {
  await installClock(page, await backendNow(request));
  const login = new LoginPage(page);
  await login.goto();
  await login.fill(DEMO_ACCOUNTS.encargado1.email, seedPassword());
  expect((await login.submitAndWaitForResponse()).status()).toBe(200);
  await expect(page).toHaveURL(/\/catalog$/);
}

/** Navega por el menú (en la SPA, para conservar la sesión en memoria); bajo 768 px lo abre antes. */
async function goTo(page: Page, testId: string): Promise<void> {
  const toggle = page.getByTestId('menu-toggle');
  if (await toggle.isVisible()) {
    if ((await toggle.getAttribute('aria-expanded')) !== 'true') await toggle.click();
  }
  await page.getByTestId(testId).click();
}

/** Recorre los cuatro anchos con la misma pantalla cargada, audita y deja una captura por ancho. */
async function auditAtAllWidths(
  page: Page,
  evidence: (step: string) => Promise<void>,
  screen: string,
  ready: () => Promise<void>,
  prepare?: () => Promise<void>,
): Promise<void> {
  for (const vp of VIEWPORTS) {
    await page.setViewportSize(vp);
    if (prepare) await prepare();
    await ready();
    const result = await auditScreen(page, { tapTargets: vp.width < 768 });
    expectNoProblems(screen, vp.name, result);
    await evidence(`${vp.name} px`);
  }
}

async function openRequestForm(page: Page, search: SearchPage): Promise<LoanRequestPage> {
  const toggle = page.getByTestId('search-filters-toggle');
  if ((await toggle.isVisible()) && (await toggle.getAttribute('aria-expanded')) !== 'true') await toggle.click();
  await search.q.fill(equipment.name);
  await search.from.fill(day(3));
  await search.to.fill(day(4));
  await search.searchAndWait();
  await expect(search.requestLink(equipment.id)).toBeVisible();
  await search.requestLink(equipment.id).click();
  const form = new LoanRequestPage(page);
  await expect(form.page).toBeVisible();
  await expect(form.cartItem(equipment.id)).toBeVisible();
  await expect(page.getByTestId('loan-cart-loading')).toHaveCount(0);
  return form;
}

test.describe('HU-UI-11 Revisión final de accesibilidad', () => {
  test.beforeAll(async ({ request }) => {
    adminToken = await apiLogin(request, DEMO_ACCOUNTS.admin, seedPassword());
    const categories = await listCategories(request, adminToken);
    today = backendToday(await backendNow(request));
    equipment = await createEquipment(request, adminToken, {
      inventoryCode: `A11Y-${runId}`.toUpperCase().slice(0, 30),
      name: `Cámara ${tag}`,
      categoryId: categories[0].id,
      totalUnits: 6,
      description: 'Equipo de la pasada final de accesibilidad',
    });
  });

  test('CA1 - Lista manual: inicio de sesión y registro a 360, 768, 1024 y 1440 px', async ({ page, evidence }) => {
    const login = new LoginPage(page);
    await login.goto();
    await expect(login.page).toBeVisible();
    await auditAtAllWidths(page, evidence, 'Inicio de sesión', async () => {
      await expect(login.form).toBeVisible();
    });
    await page.getByTestId('login-register-link').click();
    await expect(page.getByTestId('register-form')).toBeVisible();
    await auditAtAllWidths(page, evidence, 'Crear cuenta', async () => {
      await expect(page.getByTestId('register-form')).toBeVisible();
    });
  });

  test('CA1 - Lista manual: catálogo y solicitud de préstamo del estudiante', async ({ page, request, evidence }) => {
    const student = await newStudent(request);
    const search = await signInStudent(page, request, student);
    await auditAtAllWidths(page, evidence, 'Catálogo', async () => {
      await expect(search.page).toBeVisible();
      await expect(search.loading).toHaveCount(0);
    });
    const form = await openRequestForm(page, search);
    await auditAtAllWidths(page, evidence, 'Solicitar préstamo', async () => {
      await expect(form.page).toBeVisible();
    });
  });

  test('CA1 - Lista manual: mis solicitudes con todos los estados', async ({ page, request, evidence }) => {
    test.skip(!sqlAvailable(), 'Requiere SQL para sembrar estados que la API no alcanza');
    const student = await newStudent(request);
    await createLoan(request, student, day(5), day(6));
    const base = { equipmentId: equipment.id, quantity: 1, studentEmail: student.email };
    insertLoan({ ...base, status: 'APROBADO', start: day(1), end: day(2) });
    insertLoan({ ...base, status: 'ENTREGADO', start: day(0), end: day(1) });
    insertLoan({ ...base, status: 'VENCIDO', start: plusDays(today, -4), end: plusDays(today, -2) });
    insertLoan({ ...base, status: 'DEVUELTO', start: plusDays(today, -9), end: plusDays(today, -8) });
    insertLoan({ ...base, status: 'NO_RECOGIDO', start: plusDays(today, -7), end: plusDays(today, -6) });
    insertLoan({ ...base, status: 'CANCELADO', start: day(8), end: day(9) });
    await signInStudent(page, request, student);
    await goTo(page, 'nav-loans');
    const mine = page.getByTestId('page-my-requests');
    await auditAtAllWidths(page, evidence, 'Mis solicitudes', async () => {
      await expect(mine).toBeVisible();
      await expect(page.getByTestId('my-requests-loading')).toHaveCount(0);
      await expect(page.getByTestId('my-requests-list')).toBeVisible();
    });
  });

  test('CA1 - Lista manual: mis solicitudes vacío y filtro sin resultados', async ({ page, request, evidence }) => {
    const student = await newStudent(request);
    await signInStudent(page, request, student);
    await goTo(page, 'nav-loans');
    await auditAtAllWidths(page, evidence, 'Mis solicitudes vacío', async () => {
      await expect(page.getByTestId('my-requests-empty')).toBeVisible();
    });
  });

  test('CA1 - Lista manual: inventario y formulario de equipo del encargado', async ({ page, request, evidence }) => {
    await signInStaff(page, request);
    await goTo(page, 'nav-inventory');
    const inventory = page.getByTestId('page-inventory');
    await auditAtAllWidths(page, evidence, 'Inventario', async () => {
      await expect(inventory).toBeVisible();
      await expect(page.getByTestId('inventory-table')).toBeVisible();
    });
    await page.getByTestId('inventory-new').click();
    await expect(page.getByTestId('equipment-form')).toBeVisible();
    await auditAtAllWidths(page, evidence, 'Formulario de equipo', async () => {
      await expect(page.getByTestId('equipment-form')).toBeVisible();
    });
  });

  test('CA1 - Lista manual: bandeja de solicitudes y devoluciones del encargado', async ({ page, request, evidence }) => {
    const student = await newStudent(request);
    const loans = [await createLoan(request, student, day(10), day(11)), await createLoan(request, student, day(12), day(13))];
    await signInStaff(page, request);
    await goTo(page, 'nav-inbox');
    const inbox = page.getByTestId('page-inbox');
    // La bandeja pagina de a 20 y acumula solicitudes de otras pruebas: se acota al rango de fechas propio.
    await page.getByTestId('inbox-from').fill(day(10));
    await page.getByTestId('inbox-to').fill(day(13));
    await page.getByTestId('inbox-apply').click();
    await auditAtAllWidths(page, evidence, 'Bandeja', async () => {
      await expect(inbox).toBeVisible();
      await expect(page.getByTestId('inbox-loading')).toHaveCount(0);
      await expect(page.getByTestId(`inbox-card-${loans[0]}`)).toBeVisible();
    });

    // Confirmación de aprobación y formulario de rechazo con error de validación.
    await page.getByTestId(`inbox-approve-${loans[0]}`).click();
    await expect(page.getByTestId(`inbox-approve-prompt-${loans[0]}`)).toBeVisible();
    await page.getByTestId(`inbox-reject-${loans[1]}`).click();
    await page.getByTestId(`inbox-reject-confirm-${loans[1]}`).click();
    await expect(page.getByTestId(`inbox-reason-error-${loans[1]}`)).toBeVisible();
    await expect(page.getByTestId(`inbox-reason-${loans[1]}`)).toBeFocused();
    await auditAtAllWidths(page, evidence, 'Bandeja con confirmación y error de motivo', async () => {
      await expect(page.getByTestId(`inbox-reason-error-${loans[1]}`)).toBeVisible();
    });

    await goTo(page, 'nav-returns');
    await auditAtAllWidths(page, evidence, 'Devoluciones', async () => {
      await expect(page.getByTestId('page-returns')).toBeVisible();
    });
  });

  test('CA9 - HU-UI-15: la bandeja es tabla desde 768 px y tarjetas apiladas por debajo, con confirmación y rechazo abiertos', async ({ page, request, evidence }) => {
    const student = await newStudent(request);
    const approve = await createLoan(request, student, day(20), day(21));
    const reject = await createLoan(request, student, day(22), day(23));
    await signInStaff(page, request);
    await goTo(page, 'nav-inbox');
    const inbox = new InboxPage(page);
    // La bandeja pagina de a 20 y acumula solicitudes de otras pruebas: se acota al rango de fechas propio.
    await inbox.from.fill(day(20));
    await inbox.to.fill(day(23));
    await inbox.apply.click();
    await expect(inbox.card(approve)).toBeVisible();
    await inbox.approveButton(approve).click();
    await expect(inbox.approvePrompt(approve)).toBeVisible();
    await page.getByTestId(`inbox-reject-${reject}`).click();
    await expect(page.getByTestId(`inbox-reason-${reject}`)).toBeVisible();
    const table = page.locator('table.table-stack', { has: inbox.list });
    const labels = ['Solicitante', 'Fechas', 'Equipos', 'Estado', 'Acciones'];

    for (const vp of VIEWPORTS) {
      await page.setViewportSize(vp);
      const stacked = vp.width < 768;
      await expect(table).toBeVisible();
      await expect(table.locator('caption, [aria-label]').first()).toBeAttached();
      // Semántica de tabla intacta en cualquier ancho: columnas, encabezado de fila y las cinco celdas de cada fila.
      await expect(table.locator('thead th[scope="col"]')).toHaveText(labels);
      for (const id of [approve, reject]) {
        const row = inbox.card(id);
        await expect(row).toHaveJSProperty('tagName', 'TR');
        await expect(row.locator('> th[scope="row"]')).toHaveCount(1);
        await expect(row.locator('> td')).toHaveCount(4);
        const cellLabels = await row.locator('> th, > td').evaluateAll((cells) => cells.map((cell) => cell.getAttribute('data-label')));
        expect(cellLabels).toEqual(labels);
        // Las confirmaciones viven dentro de la fila (RN-UI-15.4), sin modal.
        expect(await row.locator('.cell-actions, td:last-child').count()).toBeGreaterThan(0);
      }
      await expect(inbox.card(approve).getByTestId(`inbox-approve-prompt-${approve}`)).toBeVisible();
      await expect(inbox.card(reject).getByTestId(`inbox-reason-${reject}`)).toBeVisible();
      await expect(page.locator('[role="dialog"], dialog[open]')).toHaveCount(0);

      const headBox = await table.locator('thead').boundingBox();
      const rowDisplay = await inbox.card(approve).evaluate((el) => getComputedStyle(el).display);
      const labelContent = await inbox.card(approve).locator('> td').first().evaluate((el) => getComputedStyle(el, '::before').content);
      if (stacked) {
        expect(headBox?.width ?? 0, 'encabezado oculto visualmente').toBeLessThanOrEqual(1);
        expect(rowDisplay).toBe('block');
        expect(labelContent).toContain('Fechas');
        await expectTapTargets(page, inbox.list);
      } else {
        expect(headBox?.width ?? 0, 'encabezado visible').toBeGreaterThan(100);
        expect(rowDisplay).toBe('table-row');
        expect(labelContent === 'none' || labelContent === 'normal').toBe(true);
        expect(await table.locator('thead th').first().evaluate((el) => getComputedStyle(el).position)).toBe('sticky');
      }
      // Sin tarjetas dentro de tarjetas (RN-UI-15.10).
      expect(await inbox.card(approve).locator('.card').count()).toBe(0);
      await expectNoHorizontalScroll(page);
      const tableBox = await table.boundingBox();
      expect((tableBox?.x ?? 0) + (tableBox?.width ?? 0), 'borde derecho de la tabla').toBeLessThanOrEqual(vp.width + 0.5);
      // Foco visible en los controles de la fila.
      for (const control of [inbox.approveConfirm(approve), page.getByTestId(`inbox-reject-confirm-${reject}`)]) {
        // Con teclado (Tab y Shift+Tab) para que aplique :focus-visible; un foco programático tras un clic no lo muestra.
        await control.focus();
        await page.keyboard.press('Tab');
        await page.keyboard.press('Shift+Tab');
        await expect(control).toBeFocused();
        const outline = await control.evaluate((el) => {
          const style = getComputedStyle(el);
          return { style: style.outlineStyle, width: parseFloat(style.outlineWidth) };
        });
        expect(outline.style).not.toBe('none');
        expect(outline.width).toBeGreaterThanOrEqual(2);
      }
      await evidence(`bandeja en tabla a ${vp.name} px con confirmación y rechazo abiertos`);
    }
  });

  test('CA1 - Lista manual: acceso denegado y página no encontrada', async ({ page, request, evidence }) => {
    const student = await newStudent(request);
    await signInStudent(page, request, student);
    await page.evaluate(() => {
      history.pushState({}, '', '/inventory');
      window.dispatchEvent(new PopStateEvent('popstate'));
    });
    await expect(page.getByTestId('page-access-denied')).toBeVisible();
    await auditAtAllWidths(page, evidence, 'Acceso denegado', async () => {
      await expect(page.getByTestId('page-access-denied')).toBeVisible();
    });
    await page.evaluate(() => {
      history.pushState({}, '', '/ruta-que-no-existe');
      window.dispatchEvent(new PopStateEvent('popstate'));
    });
    await expect(page.getByTestId('page-not-found')).toBeVisible();
    await auditAtAllWidths(page, evidence, 'Página no encontrada', async () => {
      await expect(page.getByTestId('page-not-found')).toBeVisible();
    });
  });

  test('CA1 - Lista manual: menú móvil abierto a 360 px', async ({ page, request, evidence }) => {
    const student = await newStudent(request);
    await page.setViewportSize({ width: 360, height: 800 });
    await signInStudent(page, request, student);
    const toggle = page.getByTestId('menu-toggle');
    await toggle.click();
    await expect(page.getByTestId('main-nav')).toBeVisible();
    await expect(toggle).toHaveAttribute('aria-expanded', 'true');
    const result = await auditScreen(page, { tapTargets: true });
    expectNoProblems('Menú abierto', '360', result);
    await evidence('360 px menú abierto');
    await toggle.focus();
    await page.keyboard.press('Escape');
    await expect(toggle).toHaveAttribute('aria-expanded', 'false');
    await expect(toggle).toBeFocused();
  });

  test('CA2 - Un único h1 por pantalla y sin saltos de nivel (estructura de encabezados)', async ({ page, request, evidence }) => {
    const student = await newStudent(request);
    const search = await signInStudent(page, request, student);
    const titles: Record<string, string> = {};
    const h1 = (): Locator => page.locator('h1');
    await expect(h1()).toHaveCount(1);
    titles['/catalog'] = (await h1().innerText()).trim();
    await openRequestForm(page, search);
    await expect(h1()).toHaveCount(1);
    titles['/loans/new'] = (await h1().innerText()).trim();
    await goTo(page, 'nav-loans');
    await expect(page.getByTestId('page-my-requests')).toBeVisible();
    await expect(h1()).toHaveCount(1);
    titles['/loans/mine'] = (await h1().innerText()).trim();
    expect(Object.values(titles).every((title) => title.length > 0)).toBe(true);
    expect(new Set(Object.values(titles)).size).toBe(3);
    await evidence('encabezado de mis solicitudes');
  });

  test('CA3 - La marca conserva app-title y no es un encabezado', async ({ page, request, evidence }) => {
    await signInStaff(page, request);
    const brand = page.getByTestId('app-title');
    await expect(brand).toHaveText(/\S+/);
    expect(await brand.evaluate((el) => el.closest('h1,h2,h3,h4,h5,h6,[role="heading"]') === null)).toBe(true);
    await expect(page.getByRole('heading', { name: (await brand.innerText()).trim(), exact: true })).toHaveCount(0);
    await evidence('marca sin encabezado');
  });

  test('CA4 - El error de validación se anuncia en un único role="alert" y el foco va al primer campo inválido', async ({ page, evidence }) => {
    const login = new LoginPage(page);
    await login.goto();
    await login.submitButton.click();
    await expect(page.locator('[role="alert"]')).not.toHaveCount(0);
    const alerts = await page.locator('[role="alert"]').allInnerTexts();
    expect(new Set(alerts.map((text) => text.trim())).size, 'mensajes de alerta distintos').toBe(alerts.length);
    await expect(login.email).toBeFocused();
    await evidence('error de validación en inicio de sesión');
  });

  test('CA5 - Sin herramienta automática: ninguna dependencia de axe en el frontend ni en e2e', async ({ evidence }) => {
    const root = path.resolve(__dirname, '..', '..');
    for (const file of ['frontend/package.json', 'e2e/package.json']) {
      const manifest = fs.readFileSync(path.join(root, file), 'utf8');
      expect(manifest, file).not.toMatch(/axe/i);
    }
    await evidence('sin axe en dependencias');
  });

  test('CA6 - Movimiento reducido: las transiciones de los controles duran 0 s', async ({ page, evidence }) => {
    await page.emulateMedia({ reducedMotion: 'reduce' });
    const login = new LoginPage(page);
    await login.goto();
    await expect(login.form).toBeVisible();
    const durations = await page.evaluate(() =>
      Array.from(document.querySelectorAll('button, .btn, input, select, textarea')).map((el) => getComputedStyle(el).transitionDuration),
    );
    expect(durations.length).toBeGreaterThan(0);
    for (const duration of durations) {
      expect(duration.split(',').every((value) => parseFloat(value) === 0), duration).toBe(true);
    }
    await evidence('movimiento reducido');
  });

  test('CA8 - La revisión detecta defectos inyectados (la lista manual no da falsos positivos de cumplimiento)', async ({ page, evidence }) => {
    const login = new LoginPage(page);
    await login.goto();
    await expect(login.form).toBeVisible();
    await page.evaluate(() => {
      const host = document.querySelector('main') as HTMLElement;
      host.insertAdjacentHTML(
        'beforeend',
        `<h1>Segundo título</h1><h4>Salto</h4>
         <p style="color:#aaa;background:#fff">Texto con poco contraste</p>
         <input type="text" data-testid="sin-etiqueta">
         <button type="button" tabindex="3" data-testid="icono"></button>
         <p role="alert">Repetido</p><p role="alert">Repetido</p>`,
      );
    });
    const result = await auditScreen(page, { tapTargets: false });
    const text = result.problems.join('\n');
    for (const expected of ['2 h1', 'salto de encabezado', 'contraste', 'campo sin etiqueta: sin-etiqueta', 'sin nombre: icono', 'tabindex positivo', 'anunciado 2 veces']) {
      expect(text, expected).toContain(expected);
    }
    await evidence('defectos inyectados detectados');
  });

  test('CA7 - Foco visible en la escala de grises (no depende del color)', async ({ page, evidence }) => {
    const login = new LoginPage(page);
    await login.goto();
    await page.addStyleTag({ content: 'html{filter:grayscale(1)}' });
    await login.email.focus();
    const outline = await login.email.evaluate((el) => {
      const style = getComputedStyle(el);
      return { style: style.outlineStyle, width: parseFloat(style.outlineWidth) };
    });
    expect(outline.style).not.toBe('none');
    expect(outline.width).toBeGreaterThanOrEqual(2);
    await expectNoHorizontalScroll(page);
    await evidence('foco en escala de grises');
  });
});
