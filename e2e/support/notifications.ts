import { type APIRequestContext, expect } from '@playwright/test';

import { bearer } from './api';

export interface ApiNotification {
  id: number;
  type: string;
  loanId: number;
  requester: string;
  items: { name: string; quantity: number }[];
  startDate: string;
  endDate: string;
  reason: string | null;
  readAt: string | null;
  createdAt: string;
}

/** Alertas propias (la primera página, más reciente primero). */
export async function listNotifications(request: APIRequestContext, token: string, query = 'size=50'): Promise<ApiNotification[]> {
  const response = await request.get(`/api/notifications?${query}`, { headers: bearer(token) });
  expect(response.status(), await response.text()).toBe(200);
  return ((await response.json()) as { content: ApiNotification[] }).content;
}

export async function unreadCount(request: APIRequestContext, token: string): Promise<number> {
  const response = await request.get('/api/notifications/unread-count', { headers: bearer(token) });
  expect(response.status()).toBe(200);
  return ((await response.json()) as { count: number }).count;
}
