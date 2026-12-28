import { test, expect } from '../support/evidence';
import { RegisterPage } from '../pages/register.page';

test.use({ funcionalidad: 'registro' });

// Correo unico por ejecucion (A-7): sin "+", dominio institucional. No se borra nada entre ejecuciones.
const runId = Date.now().toString(36);
const emailFor = (label: string): string => `e2e.${runId}.${label}@institucion.edu`;
const PASSWORD = 'Clave2024';
const NAME = 'Ana Pérez';

test.describe('HU-01a Registro de cuenta de estudiante', () => {
  const duplicatedEmail = emailFor('dup');

  test.beforeAll(async ({ request }) => {
    // Datos propios creados por la API: la cuenta que luego se intenta registrar de nuevo (CA2).
    const response = await request.post('/api/auth/register', {
      data: { fullName: 'Cuenta Previa', email: duplicatedEmail, password: PASSWORD },
    });
    expect(response.status()).toBe(201);
  });

  test('CA1 - Registro correcto crea la cuenta y lleva a iniciar sesión @smoke', async ({
    page,
    evidence,
  }) => {
    const register = new RegisterPage(page);
    const email = emailFor('ok');
    await register.goto();
    await expect(register.page).toBeVisible();
    await evidence('formulario-vacio');

    await register.fill({ fullName: NAME, email, password: PASSWORD });
    await evidence('formulario-completado');

    const response = await register.submitAndWaitForResponse();
    expect(response.status()).toBe(201);
    await expect(page).toHaveURL(/\/login\?registered=true$/);
    await expect(page.getByTestId('page-login')).toBeVisible();
    await evidence('cuenta-creada-redirige-a-login');
  });

  test('CA2 - Correo ya registrado muestra "Ya existe una cuenta asociada a ese correo"', async ({
    page,
    evidence,
  }) => {
    const register = new RegisterPage(page);
    await register.goto();
    await register.fill({ fullName: NAME, email: duplicatedEmail, password: PASSWORD });
    await evidence('formulario-con-correo-existente');

    const response = await register.submitAndWaitForResponse();
    expect(response.status()).toBe(409);
    await expect(register.emailError).toHaveText('Ya existe una cuenta asociada a ese correo');
    await expect(page).toHaveURL(/\/register$/);
    await evidence('rechazo-correo-ya-registrado');
  });

  test('CA3 - Correo no institucional muestra "Usa tu correo institucional"', async ({
    page,
    evidence,
  }) => {
    const register = new RegisterPage(page);
    await register.goto();
    await register.fill({ fullName: NAME, email: 'ana@gmail.com', password: PASSWORD });
    await evidence('formulario-con-correo-gmail');

    await register.submit();
    await expect(register.emailError).toHaveText('Usa tu correo institucional');
    await expect(page).toHaveURL(/\/register$/);
    await evidence('rechazo-correo-no-institucional');
  });

  test('CA4 - Contraseña "abc123" muestra el mensaje de política de contraseña', async ({
    page,
    evidence,
  }) => {
    const register = new RegisterPage(page);
    await register.goto();
    await register.fill({ fullName: NAME, email: emailFor('weak'), password: 'abc123' });
    await evidence('formulario-con-contrasena-corta');

    await register.submit();
    await expect(register.passwordError).toHaveText(
      'La contraseña debe tener al menos 8 caracteres, una letra y un número',
    );
    await expect(page).toHaveURL(/\/register$/);
    await evidence('rechazo-contrasena-debil');
  });

  test('CA5 - Sin elección de rol: la cuenta nace como ESTUDIANTE', async ({ page, evidence }) => {
    const register = new RegisterPage(page);
    await register.goto();
    await expect(register.form.locator('select, input[type="radio"], input[type="checkbox"]')).toHaveCount(0);
    await expect(register.page).not.toContainText(/ENCARGADO|ADMIN/);
    await evidence('formulario-sin-opciones-de-rol');

    await register.fill({ fullName: NAME, email: emailFor('role'), password: PASSWORD });
    const response = await register.submitAndWaitForResponse();
    expect(response.request().postDataJSON()).not.toHaveProperty('role');
    expect(response.status()).toBe(201);
    const body = (await response.json()) as { role: string; email: string };
    expect(body.role).toBe('ESTUDIANTE');
    expect(body.email).toBe(emailFor('role'));
    await expect(page).toHaveURL(/\/login\?registered=true$/);
    await evidence('rol-estudiante-confirmado-por-la-api');
  });
});
