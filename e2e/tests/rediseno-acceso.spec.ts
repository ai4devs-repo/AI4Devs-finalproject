import { test, expect } from '../support/evidence';
import { LoginPage } from '../pages/login.page';
import { RegisterPage } from '../pages/register.page';
import {
  VIEWPORTS,
  expectFitsViewport,
  expectNoHorizontalScroll,
  expectTapTargets,
} from '../support/responsive';

test.use({ funcionalidad: 'rediseno-acceso' });

test.describe('HU-UI-08 Acceso: inicio de sesión y registro', () => {
  for (const vp of VIEWPORTS) {
    test(`CA1 - Inicio de sesión sin desplazamiento horizontal y con controles de 44 px a ${vp.name} px`, async ({
      page,
      evidence,
    }) => {
      const login = new LoginPage(page);
      await page.setViewportSize(vp);
      await login.goto();
      await expect(login.page).toBeVisible();
      await expect(login.page).toContainText('PrestaLab');
      await expectNoHorizontalScroll(page);
      await expectFitsViewport(page, login.page);
      await expectTapTargets(page, login.page);
      const box = await login.form.boundingBox();
      expect(box).not.toBeNull();
      expect(box!.width).toBeLessThanOrEqual(448.5);
      await expect(page.getByLabel('Correo')).toBeVisible();
      await expect(page.getByLabel('Contraseña')).toBeVisible();
      await evidence(`inicio de sesion ${vp.name} px`);
    });

    test(`CA2 - Registro sin desplazamiento horizontal y con controles de 44 px a ${vp.name} px`, async ({
      page,
      evidence,
    }) => {
      const register = new RegisterPage(page);
      await page.setViewportSize(vp);
      await register.goto();
      await expect(register.page).toBeVisible();
      await expect(register.page).toContainText('PrestaLab');
      await expect(register.loginLink).toHaveText('Inicia sesión');
      await expect(register.form.locator('select, input[type="radio"], input[type="checkbox"]')).toHaveCount(0);
      await expectNoHorizontalScroll(page);
      await expectFitsViewport(page, register.page);
      await expectTapTargets(page, register.page);
      await evidence(`registro ${vp.name} px`);
    });
  }

  test('CA3 - Campos vacíos: errores por campo, aria-invalid y foco en el primero', async ({ page, evidence }) => {
    const login = new LoginPage(page);
    await page.setViewportSize({ width: 360, height: 800 });
    await login.goto();
    await login.submitButton.click();
    await expect(page.getByTestId('login-email-error')).toHaveText('Ingresa tu correo');
    await expect(page.getByTestId('login-password-error')).toHaveText('Ingresa tu contraseña');
    await expect(login.email).toHaveAttribute('aria-invalid', 'true');
    await expect(login.password).toHaveAttribute('aria-invalid', 'true');
    await expect(login.email).toHaveAttribute('aria-describedby', 'login-email-error');
    await expect(login.email).toBeFocused();
    await expectNoHorizontalScroll(page);
    await evidence('errores-de-campos-vacios');

    await login.email.fill('ana@institucion.edu');
    await login.submitButton.click();
    await expect(login.password).toBeFocused();
    await evidence('foco-en-contrasena');
  });

  test('CA4 - Registro con errores enfoca el primer campo inválido', async ({ page, evidence }) => {
    const register = new RegisterPage(page);
    await page.setViewportSize({ width: 360, height: 800 });
    await register.goto();
    await register.submitButton.click();
    await expect(register.fullNameError).toHaveText('Ingresa tu nombre completo');
    await expect(register.fullName).toHaveAttribute('aria-invalid', 'true');
    await expect(register.fullName).toBeFocused();
    await evidence('registro-con-errores');
  });

  test('CA5 - Credenciales inválidas con aviso genérico, icono y role alert', async ({ page, evidence }) => {
    const login = new LoginPage(page);
    await page.setViewportSize({ width: 360, height: 800 });
    await login.goto();
    await login.fill('nadie.inexistente@institucion.edu', 'Otra2024x');
    const response = await login.submitAndWaitForResponse();
    expect(response.status()).toBe(401);
    await expect(login.error).toHaveText('Credenciales inválidas');
    await expect(login.error).toHaveAttribute('role', 'alert');
    await expect(login.error.locator('svg')).toHaveAttribute('aria-hidden', 'true');
    await expectNoHorizontalScroll(page);
    await evidence('credenciales-invalidas');
  });

  test('CA6 - Enlaces entre flujos y aviso de cuenta creada', async ({ page, evidence }) => {
    const login = new LoginPage(page);
    const register = new RegisterPage(page);
    await login.goto();
    await expect(login.registerLink).toHaveText('Crear cuenta');
    await login.registerLink.click();
    await expect(register.page).toBeVisible();
    await register.loginLink.click();
    await expect(login.page).toBeVisible();
    await login.goto('?registered=true');
    await expect(login.registeredNotice).toHaveText('Tu cuenta fue creada. Inicia sesión para continuar.');
    await evidence('aviso-de-cuenta-creada');
  });
});
