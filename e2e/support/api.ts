import { type APIRequestContext, expect } from '@playwright/test';

import { type DemoAccount } from './accounts';

export interface ApiEquipment {
  id: number;
  inventoryCode: string;
  name: string;
  description: string | null;
  categoryId: number;
  categoryName: string;
  totalUnits: number;
  committedUnits: number;
  status: 'DISPONIBLE' | 'MANTENIMIENTO';
  version: number;
}

export interface NewEquipment {
  inventoryCode: string;
  name: string;
  categoryId: number;
  totalUnits: number;
  status?: 'DISPONIBLE' | 'MANTENIMIENTO';
  description?: string | null;
}

/** Inicia sesión por la API y devuelve el access token. Ojo: una sola sesión por cuenta, así que no reutilices la cuenta del navegador. */
export async function apiLogin(request: APIRequestContext, account: DemoAccount, password: string): Promise<string> {
  const response = await request.post('/api/auth/login', { data: { email: account.email, password } });
  expect(response.status()).toBe(200);
  return ((await response.json()) as { accessToken: string }).accessToken;
}

export const bearer = (token: string): Record<string, string> => ({ Authorization: `Bearer ${token}` });

export async function listCategories(request: APIRequestContext, token: string): Promise<{ id: number; name: string }[]> {
  const response = await request.get('/api/categories', { headers: bearer(token) });
  expect(response.status()).toBe(200);
  return (await response.json()) as { id: number; name: string }[];
}

/** Alta por la API (datos propios de la ejecución; nunca se borra nada, A-7). */
export async function createEquipment(
  request: APIRequestContext,
  token: string,
  equipment: NewEquipment,
): Promise<ApiEquipment> {
  const response = await request.post('/api/equipment', {
    headers: bearer(token),
    data: { description: null, status: 'DISPONIBLE', ...equipment },
  });
  expect(response.status(), await response.text()).toBe(201);
  return (await response.json()) as ApiEquipment;
}

export async function getEquipment(request: APIRequestContext, token: string, id: number): Promise<ApiEquipment> {
  const response = await request.get(`/api/equipment/${id}`, { headers: bearer(token) });
  expect(response.status()).toBe(200);
  return (await response.json()) as ApiEquipment;
}
