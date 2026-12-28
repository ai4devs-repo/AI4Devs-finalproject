import { test, expect } from '../support/evidence';
import { DEMO_ACCOUNTS, seedPassword, type DemoAccount } from '../support/accounts';
import { AppShell } from '../pages/app-shell.page';
import { LoginPage } from '../pages/login.page';
import { RegisterPage } from '../pages/register.page';

test.use({ funcionalidad: 'login' });

// HU-01b. Estudiante propio de la ejecución, creado por la API (A-7); ENCARGADO y ADMIN salen del sembrador.
const runId = Date.now().toString(36);
const student: DemoAccount & { password: string } = {
  email: `e2e.${runId}.login@institucion.edu`,
  fullName: 'Ana Pérez',
  role: 'ESTUDIANTE',
  password: 'Clave2024',
};
const WRONG_PASSWORD = 'Otra2024x';
const GENERIC_MESSAGE = 'Credenciales inválidas';

interface AuthBody {
  accessToken: string;
  tokenType: string;
  expiresAt: string;
  sessionExpiresAt: string;
  user: { id: number; fullName: string; role: string };
}

test.describe('HU-01b Inicio de sesión y acceso según rol', () => {
  test.beforeAll(async ({ request }) => {
    const response = await request.post('/api/auth/register', {
      data: { fullName: student.fullName, email: student.email, password: student.password },
    });
    expect(response.status()).toBe(201);
  });

  test('CA1 - ESTUDIANTE inicia sesión y accede a las funciones de ESTUDIANTE @smoke', async ({
    page,
    evidence,
  }) => {
    const login = new LoginPage(page);
    const shell = new AppShell(page);
    await login.goto();
    await expect(login.page).toBeVisible();
    await evidence('pantalla-de-inicio-de-sesion');

    await login.fill(student.email, student.password);
    await evidence('credenciales-ingresadas');

    const response = await login.submitAndWaitForResponse();
    expect(response.status()).toBe(200);
    const body = (await response.json()) as AuthBody;
    expect(body.tokenType).toBe('Bearer');
    expect(body.user.role).toBe('ESTUDIANTE');
    expect(body.accessToken).not.toBe('');
    expect(Date.parse(body.sessionExpiresAt)).toBeGreaterThan(Date.parse(body.expiresAt));

    await expect(page).toHaveURL(/\/catalog$/);
    await expect(page.getByTestId('page-search')).toBeVisible();
    await expect(shell.userName).toHaveText(student.fullName);
    await expect(shell.userRole).toHaveText('ESTUDIANTE');
    await expect(shell.nav('nav-catalog')).toBeVisible();
    await expect(shell.nav('nav-loans')).toBeVisible();
    await expect(shell.nav('nav-inventory')).toHaveCount(0);
    await expect(shell.nav('nav-inbox')).toHaveCount(0);
    await evidence('funciones-de-estudiante-visibles');
  });

  test('CA1 - ENCARGADO sembrado inicia sesión y accede a las funciones de ENCARGADO @smoke', async ({
    page,
    evidence,
  }) => {
    const login = new LoginPage(page);
    const shell = new AppShell(page);
    const account = DEMO_ACCOUNTS.encargado1;
    await login.goto();
    await login.fill(account.email, seedPassword());
    await evidence('credenciales-de-encargado-ingresadas');

    const response = await login.submitAndWaitForResponse();
    expect(response.status()).toBe(200);
    expect(((await response.json()) as AuthBody).user.role).toBe('ENCARGADO');

    await expect(page).toHaveURL(/\/catalog$/);
    await expect(shell.userName).toHaveText(account.fullName);
    await expect(shell.userRole).toHaveText('ENCARGADO');
    await expect(shell.nav('nav-inventory')).toBeVisible();
    await expect(shell.nav('nav-inbox')).toBeVisible();
    await expect(shell.nav('nav-returns')).toBeVisible();
    await expect(shell.nav('nav-loans')).toHaveCount(0);
    await evidence('funciones-de-encargado-visibles');

    await page.goto('/inventory');
    await expect(page.getByTestId('page-inventory')).toBeVisible();
    await expect(shell.accessDenied).toHaveCount(0);
    await evidence('encargado-accede-al-inventario');
  });

  test('CA2 - Contraseña equivocada no da acceso y muestra "Credenciales inválidas"', async ({
    page,
    evidence,
  }) => {
    const login = new LoginPage(page);
    const shell = new AppShell(page);
    await login.goto();
    await login.fill(student.email, WRONG_PASSWORD);
    await evidence('contrasena-equivocada-ingresada');

    const response = await login.submitAndWaitForResponse();
    expect(response.status()).toBe(401);
    expect(((await response.json()) as { code: string }).code).toBe('INVALID_CREDENTIALS');
    await expect(login.error).toHaveText(GENERIC_MESSAGE);
    await expect(page).toHaveURL(/\/login$/);
    await expect(shell.userName).toHaveCount(0);
    await expect(shell.logoutButton).toHaveCount(0);
    await evidence('rechazo-credenciales-invalidas');
  });

  test('CA2b - Correo inexistente muestra exactamente el mismo mensaje "Credenciales inválidas"', async ({
    page,
    request,
    evidence,
  }) => {
    const login = new LoginPage(page);
    const shell = new AppShell(page);
    const unknown = `nadie.${runId}@institucion.edu`;
    await login.goto();
    await login.fill(unknown, WRONG_PASSWORD);
    await evidence('correo-inexistente-ingresado');

    const response = await login.submitAndWaitForResponse();
    expect(response.status()).toBe(401);
    await expect(login.error).toHaveText(GENERIC_MESSAGE);
    await expect(page).toHaveURL(/\/login$/);
    await expect(shell.userName).toHaveCount(0);

    // RN-01b.2: la respuesta de la API no distingue "correo inexistente" de "contraseña equivocada".
    const wrongPassword = await request.post('/api/auth/login', {
      data: { email: student.email, password: WRONG_PASSWORD },
    });
    const normalize = (p: Record<string, unknown>): Record<string, unknown> => {
      const { requestId: _requestId, timestamp: _timestamp, ...rest } = p;
      return rest;
    };
    expect(wrongPassword.status()).toBe(401);
    expect(normalize((await response.json()) as Record<string, unknown>)).toEqual(
      normalize((await wrongPassword.json()) as Record<string, unknown>),
    );
    await evidence('mismo-mensaje-que-contrasena-equivocada');
  });

  test('CA3 - ESTUDIANTE que intenta una acción de ENCARGADO ve "Acceso denegado"', async ({
    page,
    evidence,
  }) => {
    const login = new LoginPage(page);
    const shell = new AppShell(page);
    await login.goto();
    await login.fill(student.email, student.password);
    await login.submitAndWaitForResponse();
    await expect(shell.userRole).toHaveText('ESTUDIANTE');
    await evidence('estudiante-con-sesion');

    // Recarga completa: la sesión se restaura con la cookie y el guard de rol decide con el rol real.
    await page.goto('/inventory');
    await expect(page).toHaveURL(/\/access-denied$/);
    await expect(shell.accessDenied).toBeVisible();
    await expect(shell.accessDeniedMessage).toHaveText('Acceso denegado');
    await expect(page.getByTestId('page-inventory')).toHaveCount(0);
    await evidence('inventario-acceso-denegado');

    await page.goto('/loans/inbox');
    await expect(page).toHaveURL(/\/access-denied$/);
    await expect(shell.accessDeniedMessage).toHaveText('Acceso denegado');
    await expect(page.getByTestId('page-inbox')).toHaveCount(0);
    await evidence('bandeja-acceso-denegado');
  });

  test('CA4 - Sin sesión se pide iniciar sesión y no se ve ningún dato', async ({
    page,
    evidence,
  }) => {
    const login = new LoginPage(page);
    const shell = new AppShell(page);

    await page.goto('/catalog');
    await expect(page).toHaveURL(/\/login\?returnUrl=%2Fcatalog$/);
    await expect(login.page).toBeVisible();
    await expect(page.getByTestId('page-search')).toHaveCount(0);
    await expect(shell.userName).toHaveCount(0);
    await expect(shell.nav('nav-login')).toBeVisible();
    await expect(shell.nav('nav-inventory')).toHaveCount(0);
    await evidence('catalogo-sin-sesion-pide-iniciar-sesion');

    await page.goto('/loans/inbox');
    await expect(page).toHaveURL(/\/login\?returnUrl=%2Floans%2Finbox$/);
    await expect(page.getByTestId('page-inbox')).toHaveCount(0);
    await evidence('bandeja-sin-sesion-pide-iniciar-sesion');

    // La API tampoco entrega datos sin sesión.
    const me = await page.request.get('/api/auth/me');
    expect(me.status()).toBe(401);
    expect(((await me.json()) as { code: string }).code).toBe('UNAUTHENTICATED');
    await evidence('api-responde-401-sin-sesion');
  });

  test('CA5 - La cuenta ADMIN inicial inicia sesión y accede a las funciones de ADMIN @smoke', async ({
    page,
    evidence,
  }) => {
    const login = new LoginPage(page);
    const shell = new AppShell(page);
    const account = DEMO_ACCOUNTS.admin;
    await login.goto();
    await login.fill(account.email, seedPassword());
    await evidence('credenciales-de-admin-ingresadas');

    const response = await login.submitAndWaitForResponse();
    expect(response.status()).toBe(200);
    const body = (await response.json()) as AuthBody;
    expect(body.user.role).toBe('ADMIN');
    // Vida máxima de la sesión del ADMIN: 8 horas (CLAUDE.md). Se mide contra el reloj del backend
    // (perfil e2e, desplazado), no contra el del navegador: expiresAt = emisión + 15 min.
    const hoursAfterIssue = (Date.parse(body.sessionExpiresAt) - Date.parse(body.expiresAt)) / 3_600_000;
    expect(hoursAfterIssue).toBeGreaterThan(7.5);
    expect(hoursAfterIssue).toBeLessThan(8);

    await expect(page).toHaveURL(/\/catalog$/);
    await expect(shell.userName).toHaveText(account.fullName);
    await expect(shell.userRole).toHaveText('ADMIN');
    await expect(shell.nav('nav-inventory')).toBeVisible();
    await expect(shell.nav('nav-inbox')).toBeVisible();
    await evidence('funciones-de-admin-visibles');

    await page.goto('/inventory');
    await expect(page.getByTestId('page-inventory')).toBeVisible();
    await evidence('admin-accede-al-inventario');
  });

  // Base de sesión (PLAB-12/50): lo que sostiene a los criterios anteriores de extremo a extremo.

  test('Sesión - recargar la página restaura la sesión con la cookie de renovación', async ({
    page,
    evidence,
  }) => {
    const login = new LoginPage(page);
    const shell = new AppShell(page);
    await login.goto();
    await login.fill(student.email, student.password);
    await login.submitAndWaitForResponse();
    await expect(shell.userName).toHaveText(student.fullName);
    await evidence('sesion-iniciada');

    const [refresh] = await Promise.all([
      page.waitForResponse(
        (r) => r.url().endsWith('/api/auth/refresh') && r.request().method() === 'POST',
      ),
      page.reload(),
    ]);
    expect(refresh.status()).toBe(200);
    await expect(shell.userName).toHaveText(student.fullName);
    await expect(shell.userRole).toHaveText('ESTUDIANTE');
    await expect(page.getByTestId('page-search')).toBeVisible();
    await evidence('sesion-restaurada-tras-recargar');
  });

  test('Sesión - el refresh token va en cookie HttpOnly y el access token no se guarda en el navegador', async ({
    page,
    context,
    evidence,
  }) => {
    const login = new LoginPage(page);
    const shell = new AppShell(page);
    await login.goto();
    await login.fill(student.email, student.password);
    const response = await login.submitAndWaitForResponse();
    const body = (await response.json()) as AuthBody;
    await expect(shell.userName).toHaveText(student.fullName);

    const cookie = (await context.cookies()).find((c) => c.name === 'prestalab_rt');
    expect(cookie).toBeDefined();
    expect(cookie?.httpOnly).toBe(true);
    expect(cookie?.sameSite).toBe('Strict');
    expect(cookie?.path).toBe('/api/auth');

    const exposed = await page.evaluate(() => ({
      cookies: document.cookie,
      local: JSON.stringify({ ...localStorage }),
      session: JSON.stringify({ ...sessionStorage }),
    }));
    expect(exposed.cookies).not.toContain('prestalab_rt');
    expect(exposed.local).not.toContain(body.accessToken);
    expect(exposed.session).not.toContain(body.accessToken);
    expect(exposed.local).toBe('{}');
    expect(exposed.session).toBe('{}');
    await evidence('cookie-httponly-y-token-solo-en-memoria');
  });

  test('Sesión - cerrar sesión revoca la sesión y las rutas protegidas vuelven a pedir inicio de sesión', async ({
    page,
    context,
    evidence,
  }) => {
    const login = new LoginPage(page);
    const shell = new AppShell(page);
    await login.goto();
    await login.fill(student.email, student.password);
    await login.submitAndWaitForResponse();
    await expect(shell.userName).toHaveText(student.fullName);
    await evidence('sesion-iniciada');

    const response = await shell.logout();
    expect(response.status()).toBe(204);
    await expect(page).toHaveURL(/\/login$/);
    await expect(shell.userName).toHaveCount(0);
    await expect(shell.nav('nav-login')).toBeVisible();
    expect((await context.cookies()).some((c) => c.name === 'prestalab_rt' && c.value !== '')).toBe(
      false,
    );
    await evidence('sesion-cerrada');

    await page.goto('/catalog');
    await expect(page).toHaveURL(/\/login\?returnUrl=%2Fcatalog$/);
    await expect(page.getByTestId('page-search')).toHaveCount(0);
    await evidence('catalogo-vuelve-a-pedir-inicio-de-sesion');
  });

  test('Sesión - tras iniciar sesión se vuelve a la ruta que se había pedido', async ({
    page,
    evidence,
  }) => {
    const login = new LoginPage(page);
    await page.goto('/loans/mine');
    await expect(page).toHaveURL(/\/login\?returnUrl=%2Floans%2Fmine$/);
    await evidence('ruta-protegida-pide-inicio-de-sesion');

    await login.fill(student.email, student.password);
    await login.submitAndWaitForResponse();
    await expect(page).toHaveURL(/\/loans\/mine$/);
    await expect(page.getByTestId('page-my-requests')).toBeVisible();
    await evidence('vuelve-a-la-ruta-pedida');
  });

  test('Sesión - la cuenta recién registrada inicia sesión desde el aviso de registro', async ({
    page,
    evidence,
  }) => {
    const register = new RegisterPage(page);
    const login = new LoginPage(page);
    const shell = new AppShell(page);
    const email = `e2e.${runId}.nuevo@institucion.edu`;
    await register.goto();
    await register.fill({ fullName: 'Luis Gómez', email, password: 'Clave2024' });
    const created = await register.submitAndWaitForResponse();
    expect(created.status()).toBe(201);
    await expect(page).toHaveURL(/\/login\?registered=true$/);
    await expect(login.registeredNotice).toBeVisible();
    await evidence('aviso-de-cuenta-creada');

    await login.fill(email, 'Clave2024');
    const response = await login.submitAndWaitForResponse();
    expect(response.status()).toBe(200);
    await expect(shell.userName).toHaveText('Luis Gómez');
    await expect(shell.userRole).toHaveText('ESTUDIANTE');
    await evidence('cuenta-registrada-con-sesion');
  });

  test('Sesión - un segundo inicio de sesión desplaza al primero y no se restaura al recargar', async ({
    page,
    request,
    evidence,
  }) => {
    const login = new LoginPage(page);
    const shell = new AppShell(page);
    await login.goto();
    await login.fill(student.email, student.password);
    await login.submitAndWaitForResponse();
    await expect(shell.userName).toHaveText(student.fullName);
    await evidence('primera-sesion-activa');

    // Otro dispositivo (contexto de cookies distinto) inicia sesión con la misma cuenta (A-4).
    const other = await request.post('/api/auth/login', {
      data: { email: student.email, password: student.password },
    });
    expect(other.status()).toBe(200);

    const [refresh] = await Promise.all([
      page.waitForResponse(
        (r) => r.url().endsWith('/api/auth/refresh') && r.request().method() === 'POST',
      ),
      page.reload(),
    ]);
    expect(refresh.status()).toBe(401);
    expect(((await refresh.json()) as { code: string }).code).toBe('SESSION_REPLACED');
    await expect(page).toHaveURL(/\/login\?returnUrl=%2Fcatalog$/);
    await expect(shell.userName).toHaveCount(0);
    await evidence('primera-sesion-desplazada');
  });
});
