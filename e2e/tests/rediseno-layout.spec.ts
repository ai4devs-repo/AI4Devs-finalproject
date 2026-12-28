import { test, expect } from '../support/evidence';
import { DEMO_ACCOUNTS, seedPassword, type DemoAccount } from '../support/accounts';
import { AppShell } from '../pages/app-shell.page';
import { LoginPage } from '../pages/login.page';
import {
  VIEWPORTS,
  expectFitsViewport,
  expectFocusVisible,
  expectNoHorizontalScroll,
  expectTapTargets,
} from '../support/responsive';

test.use({ funcionalidad: 'rediseno-layout' });

const runId = Date.now().toString(36);
const student = {
  email: `e2e.${runId}.layout@institucion.edu`,
  fullName: 'Ana Pérez',
  role: 'ESTUDIANTE',
  password: 'Clave2024',
} satisfies DemoAccount & { password: string };

const STAFF_NAV = ['nav-catalog', 'nav-inventory', 'nav-inbox', 'nav-returns'] as const;

async function signIn(page: import('@playwright/test').Page, email: string, password: string): Promise<void> {
  const login = new LoginPage(page);
  await login.goto();
  await login.fill(email, password);
  const response = await login.submitAndWaitForResponse();
  expect(response.status()).toBe(200);
  await expect(page).toHaveURL(/\/catalog$/);
}

test.describe('HU-UI-04 y HU-UI-12 Layout, navegación y páginas de error', () => {
  test.beforeAll(async ({ request }) => {
    const response = await request.post('/api/auth/register', {
      data: { fullName: student.fullName, email: student.email, password: student.password },
    });
    expect(response.status()).toBe(201);
  });

  test('CA1 - Menú compacto en móvil (360 px) para ESTUDIANTE', async ({ page, evidence }) => {
    const shell = new AppShell(page);
    await page.setViewportSize({ width: 360, height: 800 });
    await signIn(page, student.email, student.password);
    await expect(page.getByTestId('menu-toggle')).toBeVisible();
    await expect(shell.nav('nav-catalog')).toBeHidden();
    await expect(shell.userName).toHaveText(student.fullName);
    await expect(shell.userRole).toHaveText('ESTUDIANTE');
    await expect(shell.logoutButton).toBeVisible();
    await evidence('menu-cerrado');

    await page.getByTestId('menu-toggle').click();
    await expect(page.getByTestId('menu-toggle')).toHaveAttribute('aria-expanded', 'true');
    await expect(shell.nav('nav-catalog')).toBeVisible();
    await expect(shell.nav('nav-loans')).toBeVisible();
    await expect(shell.nav('nav-inventory')).toHaveCount(0);
    await expect(shell.nav('nav-inbox')).toHaveCount(0);
    await expect(page.locator('[data-testid^="nav-"]')).toHaveCount(2);
    await evidence('menu-abierto');

    await page.keyboard.press('Escape');
    await expect(shell.nav('nav-catalog')).toBeHidden();
    await expect(page.getByTestId('menu-toggle')).toBeFocused();
    await page.getByTestId('menu-toggle').press('Enter');
    await expect(shell.nav('nav-loans')).toBeVisible();
    await shell.nav('nav-loans').press('Enter');
    await expect(page).toHaveURL(/\/loans\/mine$/);
    await expect(shell.nav('nav-loans')).toBeHidden();
    await evidence('menu-activado-con-teclado');
  });

  test('CA2 - Navegación completa en escritorio (1440 px) para ENCARGADO', async ({ page, evidence }) => {
    const shell = new AppShell(page);
    await page.setViewportSize({ width: 1440, height: 900 });
    await signIn(page, DEMO_ACCOUNTS.encargado1.email, seedPassword());
    await expect(page.getByTestId('menu-toggle')).toBeHidden();
    for (const id of STAFF_NAV) await expect(shell.nav(id)).toBeVisible();
    await expect(page.locator('[data-testid^="nav-"]')).toHaveCount(STAFF_NAV.length);
    await expect(shell.nav('nav-loans')).toHaveCount(0);
    await expect(shell.nav('nav-catalog')).toHaveAttribute('aria-current', 'page');
    await expect(shell.nav('nav-inventory')).not.toHaveAttribute('aria-current', 'page');
    const borde = await shell.nav('nav-catalog').evaluate((el) => getComputedStyle(el).borderBottomWidth);
    expect(parseFloat(borde)).toBeGreaterThan(0);
    await evidence('barra-de-encargado');
  });

  for (const vp of VIEWPORTS) {
    test(`CA3 - Marco sin desplazamiento horizontal a ${vp.name} px`, async ({ page, evidence }) => {
      await page.setViewportSize(vp);
      await signIn(page, DEMO_ACCOUNTS.encargado1.email, seedPassword());
      if (vp.width < 768) await page.getByTestId('menu-toggle').click();
      await expect(page.getByTestId('main-nav')).toBeVisible();
      await expectNoHorizontalScroll(page);
      await expectFitsViewport(page, page.getByTestId('app-header'));
      await expectFitsViewport(page, page.getByTestId('main-nav'));
      await expectFitsViewport(page, page.getByTestId('main-content'));
      await expectFitsViewport(page, page.getByTestId('header-actions'));
      if (vp.width < 768) await expectTapTargets(page, page.getByTestId('app-header'));
      await evidence(`${vp.name} px`);
    });
  }

  test('CA4 - Ancho máximo del contenido a 1440 px', async ({ page, evidence }) => {
    await page.setViewportSize({ width: 1440, height: 900 });
    await signIn(page, DEMO_ACCOUNTS.encargado1.email, seedPassword());
    const box = await page.getByTestId('main-content').boundingBox();
    expect(box).not.toBeNull();
    expect(box!.width).toBeLessThanOrEqual(1280.5);
    expect(Math.abs(box!.x - (1440 - box!.x - box!.width))).toBeLessThanOrEqual(1);
    await evidence('contenido-centrado');
  });

  test('CA5 - Saltar al contenido con el teclado', async ({ page, evidence }) => {
    await page.setViewportSize({ width: 360, height: 800 });
    await page.goto('/login');
    const skip = page.getByTestId('skip-link');
    await expect(skip).toBeAttached();
    await page.keyboard.press('Tab');
    await expect(skip).toBeFocused();
    await expect(skip).toBeInViewport();
    await evidence('enlace-visible-al-recibir-foco');
    await page.keyboard.press('Enter');
    await expect(page.getByTestId('main-content')).toBeFocused();
    await expect(page).toHaveURL(/\/login$/);
    await evidence('contenido-enfocado');
  });

  test('CA6 - Foco visible en la cabecera a 360 px', async ({ page, evidence }) => {
    await page.setViewportSize({ width: 360, height: 800 });
    await page.goto('/login');
    await expect(page.getByTestId('skip-link')).toBeAttached();
    await expectFocusVisible(page);
    await expect(page.getByTestId('skip-link')).toBeFocused();
    await page.keyboard.press('Tab');
    await expect(page.getByTestId('menu-toggle')).toBeFocused();
    const outline = await page.getByTestId('menu-toggle').evaluate((el) => getComputedStyle(el).outlineStyle);
    expect(outline).not.toBe('none');
    await evidence('foco-en-boton-de-menu');
  });

  test('CA7 - Marca sin encabezado conserva app-title', async ({ page, evidence }) => {
    await page.goto('/login');
    const title = page.getByTestId('app-title');
    await expect(title).toHaveText('PrestaLab');
    expect(await title.evaluate((el) => el.closest('h1, h2, h3, h4, h5, h6'))).toBeNull();
    await evidence('marca');
  });

  for (const vp of VIEWPORTS) {
    test(`CA8 - Ruta inexistente a ${vp.name} px`, async ({ page, evidence }) => {
      await page.setViewportSize(vp);
      await page.goto('/ruta-que-no-existe');
      await expect(page.getByTestId('page-not-found')).toBeVisible();
      await expect(page.getByRole('heading', { level: 1, name: 'Página no encontrada' })).toBeVisible();
      await expect(page.getByTestId('page-not-found')).toContainText('La dirección que buscas no existe.');
      const home = page.getByTestId('not-found-home');
      await expect(home).toHaveText('Ir al catálogo');
      await expectNoHorizontalScroll(page);
      if (vp.width < 768) await expectTapTargets(page, page.getByTestId('page-not-found'));
      await evidence(`${vp.name} px`);
    });

    test(`CA9 - Acceso denegado a ${vp.name} px`, async ({ page, evidence }) => {
      const shell = new AppShell(page);
      await page.setViewportSize(vp);
      await signIn(page, student.email, student.password);
      await page.goto('/inventory');
      await expect(shell.accessDenied).toBeVisible();
      await expect(page.getByRole('heading', { level: 1, name: 'Acceso denegado' })).toBeVisible();
      await expect(shell.accessDeniedMessage).toHaveText('Acceso denegado');
      await expect(shell.accessDeniedMessage).toHaveAttribute('role', 'alert');
      await expect(page.getByTestId('access-denied-detail')).toHaveText('No tienes permiso para ver esta página.');
      await expect(page.getByTestId('access-denied-home')).toHaveText('Ir al catálogo');
      await expectNoHorizontalScroll(page);
      if (vp.width < 768) await expectTapTargets(page, shell.accessDenied);
      await evidence(`${vp.name} px`);
    });
  }

  test('CA10 - Movimiento reducido sin transiciones en el menú', async ({ page, evidence }) => {
    await page.emulateMedia({ reducedMotion: 'reduce' });
    await page.setViewportSize({ width: 360, height: 800 });
    await page.goto('/login');
    const duration = await page
      .getByTestId('menu-toggle')
      .evaluate((el) => getComputedStyle(el).transitionDuration);
    expect(duration.split(',').every((d) => parseFloat(d) === 0)).toBe(true);
    await evidence('sin-transiciones');
  });
});
