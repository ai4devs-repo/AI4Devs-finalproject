import { test, expect } from '../support/evidence';
import { apiLogin, bearer } from '../support/api';
import { cronSecret, runDailyJobs, runJob } from '../support/jobs';
import { type Context, adminToken, getLoan, loginAs, managerToken, newStudent, requestLoan, setupContext } from '../support/loan-flow';
import { listNotifications } from '../support/notifications';
import { SQL_SKIP_REASON, insertLoan, sqlAvailable } from '../support/sql';
import { AppShell } from '../pages/app-shell.page';
import { MyRequestsPage } from '../pages/my-requests.page';

test.use({ funcionalidad: 'rechazo-automatico' });

// PLAB-19 (HU-05a.3, escenario 16): una SOLICITADO cuyo día de inicio ya pasó se rechaza sola, "Sin resolver a tiempo",
// en la revisión diaria (00:05; aquí se dispara con GET /api/internal/jobs/daily y el CRON_SECRET del stack). Las
// solicitudes con inicio pasado no se pueden crear por la API, así que se siembran por SQL en el stack desechable.
// El endpoint interno no usa JWT: solo el secreto.
const runId = Date.now().toString(36);
let ctx: Context;

test.describe('PLAB-19 Rechazo automático "Sin resolver a tiempo" y tareas internas', () => {
  test.beforeAll(async ({ request }) => {
    ctx = await setupContext(request, runId, { AUTO: 20 });
  });

  test('CA1 - Una solicitud con inicio ayer pasa a RECHAZADO "Sin resolver a tiempo", con historial del sistema, y el estudiante lo ve y recibe la alerta @smoke', async ({
    page,
    request,
    evidence,
  }) => {
    test.skip(!sqlAvailable(), SQL_SKIP_REASON);
    const { eq, day } = ctx;
    const student = await newStudent(request, runId, 'ca1');
    const id = insertLoan({ equipmentId: eq.AUTO.id, quantity: 1, status: 'SOLICITADO', start: day(-1), end: day(0), studentEmail: student.email });
    const manager = await managerToken(request);
    expect((await getLoan(request, manager, id)).status).toBe('SOLICITADO');

    await runDailyJobs(request);

    const loan = await getLoan(request, manager, id);
    expect(loan.status).toBe('RECHAZADO');
    expect(loan.statusHistory.at(-1)).toMatchObject({ fromStatus: 'SOLICITADO', toStatus: 'RECHAZADO', changedBy: null });
    expect((loan as unknown as { closureNote: string }).closureNote).toBe('Sin resolver a tiempo');

    const studentToken = await apiLogin(request, student, student.password);
    const alerts = await listNotifications(request, studentToken);
    expect(alerts.filter((a) => a.loanId === id).map((a) => a.type)).toEqual(['SIN_RESOLVER_A_TIEMPO']);

    await loginAs(page, request, student, student.password);
    const mine = new MyRequestsPage(page);
    await mine.open();
    await expect(mine.statusChip(id)).toHaveAttribute('data-status', 'RECHAZADO');
    await expect(mine.reason(id)).toContainText('Sin resolver a tiempo');
    await expect(new AppShell(page).bellCount).toHaveText('1');
    await evidence('mis-solicitudes-rechazada-sin-resolver-a-tiempo');
  });

  test('CA2 - Una solicitud con inicio hoy no se cierra: sigue SOLICITADO y sin alerta', async ({ request, page, evidence }) => {
    const { eq, day } = ctx;
    const { student, loan } = await requestLoan(request, runId, 'ca2', [{ equipmentId: eq.AUTO.id, quantity: 1 }], day(0), day(1));
    await runDailyJobs(request);
    await runJob(request, 'pickup-expiration');
    const manager = await managerToken(request);
    expect((await getLoan(request, manager, loan.id)).status).toBe('SOLICITADO');
    const token = await apiLogin(request, student, student.password);
    expect(await listNotifications(request, token)).toEqual([]);

    await loginAs(page, request, student, student.password);
    const mine = new MyRequestsPage(page);
    await mine.open();
    await expect(mine.statusChip(loan.id)).toHaveAttribute('data-status', 'SOLICITADO');
    await expect(new AppShell(page).bellCount).toHaveCount(0);
    await evidence('solicitud-de-hoy-sigue-solicitada');
  });

  test('CA3 - Ejecutar la revisión dos veces deja un solo historial de rechazo y una sola alerta', async ({ request, page, evidence }) => {
    test.skip(!sqlAvailable(), SQL_SKIP_REASON);
    const { eq, day } = ctx;
    const student = await newStudent(request, runId, 'ca3');
    const id = insertLoan({ equipmentId: eq.AUTO.id, quantity: 1, status: 'SOLICITADO', start: day(-2), end: day(-1), studentEmail: student.email });
    await runDailyJobs(request);
    await runDailyJobs(request);
    await Promise.all([runJob(request, 'daily-review'), runJob(request, 'daily-review')]);

    const manager = await managerToken(request);
    const loan = await getLoan(request, manager, id);
    expect(loan.status).toBe('RECHAZADO');
    expect(loan.statusHistory.filter((h) => h.toStatus === 'RECHAZADO')).toHaveLength(1);
    const token = await apiLogin(request, student, student.password);
    expect((await listNotifications(request, token)).filter((a) => a.loanId === id)).toHaveLength(1);

    await loginAs(page, request, student, student.password);
    await expect(new AppShell(page).bellCount).toHaveText('1');
    await evidence('una-sola-alerta-tras-varias-ejecuciones');
  });

  test('CA4 - La solicitud vencida cerrada por el sistema no ocupa el cupo: el estudiante conserva sus 3 solicitudes en curso reales', async ({ request, page, evidence }) => {
    test.skip(!sqlAvailable(), SQL_SKIP_REASON);
    const { eq, day } = ctx;
    const student = await newStudent(request, runId, 'ca4');
    const stale = insertLoan({ equipmentId: eq.AUTO.id, quantity: 1, status: 'SOLICITADO', start: day(-1), end: day(-1), studentEmail: student.email });
    const token = await apiLogin(request, student, student.password);
    const body = (n: number): object => ({ startDate: day(n), endDate: day(n), items: [{ equipmentId: eq.AUTO.id, quantity: 1 }] });
    for (const n of [3, 4]) {
      expect((await request.post('/api/loans', { headers: bearer(token), data: body(n) })).status()).toBe(201);
    }
    await runDailyJobs(request);
    const manager = await managerToken(request);
    expect((await getLoan(request, manager, stale)).status).toBe('RECHAZADO');
    // Con 2 en curso reales (la SOLICITADO vencida ya no cuenta) todavía cabe una tercera.
    const third = await request.post('/api/loans', { headers: bearer(token), data: body(5) });
    expect(third.status(), await third.text()).toBe(201);
    const fourth = await request.post('/api/loans', { headers: bearer(token), data: body(6) });
    expect(fourth.status()).toBe(409);

    await loginAs(page, request, student, student.password);
    const mine = new MyRequestsPage(page);
    await mine.open();
    await expect(mine.statusChip(stale)).toHaveAttribute('data-status', 'RECHAZADO');
    await evidence('cupo-sin-la-solicitud-vencida');
  });

  test('CA5 - Endpoint interno: sin secreto, secreto incorrecto o vacío responden 401 INVALID_CRON_SECRET; un nombre desconocido, 404 solo con el secreto válido', async ({
    request,
    page,
    evidence,
  }) => {
    const secret = cronSecret();
    const auth = (value: string): Record<string, string> => ({ Authorization: value });
    const attempts: Record<string, string>[] = [{}, auth('Bearer incorrecto'), auth('Bearer '), auth(`Basic ${secret}`), auth(secret.toUpperCase() === secret ? secret.toLowerCase() : secret.toUpperCase())];
    for (const path of ['/api/internal/jobs/daily', '/api/internal/jobs/daily-review', '/api/internal/jobs/pickup-expiration']) {
      for (const headers of attempts) {
        const response = await request.get(path, { headers });
        expect(response.status(), `${path} ${JSON.stringify(Object.keys(headers))}`).toBe(401);
        expect(((await response.json()) as { code: string }).code).toBe('INVALID_CRON_SECRET');
        expect(response.headers()['www-authenticate']).toBeUndefined();
      }
    }
    // Ruta codificada que intenta eludir el filtro.
    expect((await request.get('/api/%69nternal/jobs/daily')).status()).toBe(401);
    // Nombre desconocido: 401 sin secreto, 404 con él.
    expect((await request.get('/api/internal/jobs/no-existe')).status()).toBe(401);
    const unknown = await request.get('/api/internal/jobs/no-existe', { headers: auth(`Bearer ${secret}`) });
    expect(unknown.status()).toBe(404);
    expect(((await unknown.json()) as { code: string }).code).toBe('NOT_FOUND');
    // Con el secreto válido responde 204 sin cuerpo.
    const ok = await request.get('/api/internal/jobs/daily-review', { headers: auth(`Bearer ${secret}`) });
    expect(ok.status()).toBe(204);
    await page.goto('/login');
    await evidence('endpoint-interno-protegido-por-secreto');
  });

  test('CA6 - Un access token de ADMIN o de ENCARGADO no sirve en /api/internal/**', async ({ request, page, evidence }) => {
    cronSecret();
    const admin = await adminToken(request);
    const manager = await managerToken(request);
    for (const token of [admin, manager]) {
      const response = await request.get('/api/internal/jobs/daily', { headers: { Authorization: `Bearer ${token}` } });
      expect(response.status()).toBe(401);
      expect(((await response.json()) as { code: string }).code).toBe('INVALID_CRON_SECRET');
    }
    await page.goto('/login');
    await evidence('el-token-de-admin-no-sirve-en-las-tareas-internas');
  });
});
