import { LoanStatus } from '../../../shared/models/loan-status';

export interface LoanItemRequest {
  equipmentId: number;
  quantity: number;
}

export interface LoanRequest {
  startDate: string;
  endDate: string;
  items: LoanItemRequest[];
}

export interface LoanItemResponse {
  equipmentId: number;
  name: string;
  inventoryCode: string;
  quantity: number;
}

export interface LoanHistoryEntry {
  fromStatus: LoanStatus | null;
  toStatus: LoanStatus;
  changedAt: string;
  changedBy: string | null;
}

/** Préstamo completo (POST /api/loans y GET /api/loans/{id}); solo los campos que usa esta vista. */
export interface LoanResponse {
  id: number;
  status: LoanStatus;
  startDate: string;
  endDate: string;
  effectiveEndDate: string | null;
  requester: string;
  items: LoanItemResponse[];
  approvedAt?: string | null;
  pickupDeadline: string | null;
  statusHistory?: LoanHistoryEntry[];
  closureNote: string | null;
  createdAt: string;
}

export interface LoanSummaryItem {
  equipmentId: number;
  name: string;
  quantity: number;
}

export interface LoanSummaryResponse {
  id: number;
  status: LoanStatus;
  startDate: string;
  endDate: string;
  requester: string;
  items: LoanSummaryItem[];
  closureNote: string | null;
  createdAt: string;
}

export interface LoanEligibilityResponse {
  inProgressCount: number;
  limit: number;
  hasOverdueLoan?: boolean;
}

export interface MyLoansFilters {
  status: LoanStatus | null;
}

export type InboxSort = 'startDate' | 'createdAt';

/** Filtros de la bandeja del encargado (GET /api/loans). */
export interface InboxFilters {
  status: LoanStatus;
  from: string | null;
  to: string | null;
  sort: InboxSort;
}

export interface LoanRejectionRequest {
  reason: string;
}
