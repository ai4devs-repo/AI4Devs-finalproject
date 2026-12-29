export const NOTIFICATION_TYPES = [
  'PRESTAMO_VENCIDO',
  'PROXIMO_A_VENCER',
  'NO_RECOGIDO',
  'SIN_RESOLVER_A_TIEMPO',
] as const;

export type NotificationType = (typeof NOTIFICATION_TYPES)[number];

export const NOTIFICATION_TITLES: Record<NotificationType, string> = {
  PRESTAMO_VENCIDO: 'Préstamo vencido',
  PROXIMO_A_VENCER: 'Préstamo próximo a vencer',
  NO_RECOGIDO: 'Préstamo no recogido',
  SIN_RESOLVER_A_TIEMPO: 'Solicitud sin resolver a tiempo',
};

export interface NotificationItem {
  name: string;
  quantity: number;
}

export interface NotificationResponse {
  id: number;
  type: NotificationType;
  loanId: number;
  requester: string;
  items: NotificationItem[];
  startDate: string;
  endDate: string;
  reason: string | null;
  readAt: string | null;
  createdAt: string;
}
