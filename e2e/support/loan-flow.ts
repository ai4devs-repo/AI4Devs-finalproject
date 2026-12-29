import { type APIRequestContext, type APIResponse, type Page, expect } from '@playwright/test';

import { DEMO_ACCOUNTS, seedPassword, type DemoAccount } from './accounts';
import { apiLogin, bearer, createEquipment, listCategories, type ApiEquipment } from './api';
import { backendNow, backendToday, installClock } from './clock';
import { plusDays } from './sql';
import { LoginPage } from '../pages/login.page';

/**
 * Apoyo común de los E2E del ciclo de préstamo (PLAB-21, ciclo-prestamo): estudiantes y equipos propios por ejecución,
 * solicitud/aprobación/entrega por la API real y consultas de contrato. Nada se borra (A-7).
 */
export const PASSWORD = 'Clave2024';

export const ENCARGADO2: DemoAccount = {
  email: 'encargado2.demo@institucion.edu',
  fullName: 'Encargado Dos Demo',
  role: 'ENCARGADO',
};

export interface Problem {
  code: string;
  detail?: string;
  errors?: { field: string; message: string }[];
}

export interface ReturnLineBody {
  condition: string;
  quantity: number;
  notes: string | null;
}

export interface LoanBody {
  id: number;
  status: string;
  startDate: string;
  endDate: string;
  effectiveEndDate: string | null;
  requester: string;
  deliveredAt: string | null;
  returnedAt: string | null;
  statusHistory: { fromStatus: string | null; toStatus: string; changedBy: string | null }[];
  items: { equipmentId: number; name: string; quantity: number; returns: ReturnLineBody[] }[];
}

export interface Student extends DemoAccount {
  password: string;
}

export interface ReturnLineRequest {
  condition: string;
  quantity: number;
  notes?: string;
}

export interface Context {
  runId: string;
  tag: string;
  today: string;
  eq: Record<string, ApiEquipment>;
  day: (offset: number) => string;
}

export async function setupContext(request: APIRequestContext, runId: string, units: Record<string, number>): Promise<Context> {
  const tag = `e2e-${runId}`;
  const admin = await apiLogin(request, DEMO_ACCOUNTS.admin, seedPassword());
  const categoryId = (await listCategories(request, admin)).find((c) => c.name === 'Audiovisual')?.id as number;
  const today = backendToday(await backendNow(request));
  const eq: Record<string, ApiEquipment> = {};
  for (const [key, total] of Object.entries(units)) {
    eq[key] = await createEquipment(request, admin, {
      inventoryCode: `E2E-${runId}-${key}`.toUpperCase(),
      name: `Equipo ${key} ${tag}`,
      categoryId,
      totalUnits: total,
    });
  }
  return { runId, tag, today, eq, day: (offset) => plusDays(today, offset) };
}

export async function newStudent(request: APIRequestContext, runId: string, label: string): Promise<Student> {
  const email = `e2e.${runId}.${label}@institucion.edu`;
  const response = await request.post('/api/auth/register', { data: { fullName: `Estudiante ${label}`, email, password: PASSWORD } });
  expect(response.status(), await response.text()).toBe(201);
  return { email, fullName: `Estudiante ${label}`, role: 'ESTUDIANTE', password: PASSWORD };
}

/** Solicitud real por la API con un estudiante nuevo. */
export async function requestLoan(
  request: APIRequestContext,
  runId: string,
  label: string,
  items: { equipmentId: number; quantity: number }[],
  start: string,
  end: string,
): Promise<{ student: Student; loan: LoanBody }> {
  const student = await newStudent(request, runId, label);
  const token = await apiLogin(request, student, student.password);
  const response = await request.post('/api/loans', { headers: bearer(token), data: { startDate: start, endDate: end, items } });
  expect(response.status(), await response.text()).toBe(201);
  return { student, loan: (await response.json()) as LoanBody };
}

export const managerToken = (request: APIRequestContext): Promise<string> => apiLogin(request, ENCARGADO2, seedPassword());
export const adminToken = (request: APIRequestContext): Promise<string> => apiLogin(request, DEMO_ACCOUNTS.admin, seedPassword());

/** Solicita (estudiante nuevo), aprueba y entrega por la API real: el préstamo queda ENTREGADO y listo para devolver. */
export async function deliveredLoan(
  request: APIRequestContext,
  ctx: Context,
  label: string,
  items: { equipmentId: number; quantity: number }[],
  start = ctx.day(0),
  end = ctx.day(1),
): Promise<{ student: Student; loan: LoanBody; manager: string }> {
  const { student, loan } = await requestLoan(request, ctx.runId, label, items, start, end);
  const manager = await managerToken(request);
  const approval = await request.post(`/api/loans/${loan.id}/approval`, { headers: bearer(manager), data: {} });
  expect(approval.status(), await approval.text()).toBe(200);
  const delivery = await request.post(`/api/loans/${loan.id}/delivery`, { headers: bearer(manager) });
  expect(delivery.status(), await delivery.text()).toBe(200);
  return { student, loan: (await delivery.json()) as LoanBody, manager };
}

export function returnApi(
  request: APIRequestContext,
  token: string,
  id: number,
  items: { equipmentId: number; lines: ReturnLineRequest[] }[],
): Promise<APIResponse> {
  return request.post(`/api/loans/${id}/return`, { headers: bearer(token), data: { items } });
}

export async function getLoan(request: APIRequestContext, token: string, id: number): Promise<LoanBody> {
  const response = await request.get(`/api/loans/${id}`, { headers: bearer(token) });
  expect(response.status(), await response.text()).toBe(200);
  return (await response.json()) as LoanBody;
}

export const problem = async (response: { json(): Promise<unknown> }): Promise<Problem> => (await response.json()) as Problem;

/** Unidades disponibles de un equipo en un rango según GET /api/equipment (búsqueda con disponibilidad). */
export async function availableUnits(
  request: APIRequestContext,
  token: string,
  equipment: ApiEquipment,
  from: string,
  to: string,
): Promise<number | undefined> {
  const response = await request.get(`/api/equipment?from=${from}&to=${to}&q=${encodeURIComponent(equipment.name)}`, { headers: bearer(token) });
  expect(response.status()).toBe(200);
  const found = ((await response.json()) as { content: { id: number; availableUnits: number }[] }).content;
  return found.find((e) => e.id === equipment.id)?.availableUnits;
}

/** Inicia sesión en el navegador con el reloj alineado con el del backend (solo la primera vez en la página). */
export async function loginAs(page: Page, request: APIRequestContext, account: DemoAccount, password: string, align = true): Promise<void> {
  if (align) await installClock(page, await backendNow(request));
  const login = new LoginPage(page);
  await login.goto();
  await login.fill(account.email, password);
  const response = await login.submitAndWaitForResponse();
  expect(response.status()).toBe(200);
  await expect(page).toHaveURL(/\/catalog$/);
}

/** "28/12/2026" o "8/1/2026" según el relleno de ceros que use el navegador. */
export const shortDate = (isoDate: string): RegExp => {
  const [y, m, d] = isoDate.split('-');
  return new RegExp(`0?${Number(d)}/0?${Number(m)}/(${y}|${y.slice(2)})\\b`);
};
