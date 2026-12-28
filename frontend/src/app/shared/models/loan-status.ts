export type LoanStatus =
  'SOLICITADO' | 'APROBADO' | 'RECHAZADO' | 'ENTREGADO' | 'DEVUELTO' | 'VENCIDO' | 'CANCELADO';

export const LOAN_STATUSES: readonly LoanStatus[] = [
  'SOLICITADO',
  'APROBADO',
  'RECHAZADO',
  'ENTREGADO',
  'DEVUELTO',
  'VENCIDO',
  'CANCELADO',
];

export const LOAN_STATUS_LABELS: Record<LoanStatus, string> = {
  SOLICITADO: 'Solicitado',
  APROBADO: 'Aprobado',
  RECHAZADO: 'Rechazado',
  ENTREGADO: 'Entregado',
  DEVUELTO: 'Devuelto',
  VENCIDO: 'Vencido',
  CANCELADO: 'Cancelado',
};
