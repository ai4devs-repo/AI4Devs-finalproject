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

/** Préstamo completo (POST /api/loans y GET /api/loans/{id}); solo los campos que usa esta vista. */
export interface LoanResponse {
  id: number;
  status: LoanStatus;
  startDate: string;
  endDate: string;
  effectiveEndDate: string | null;
  requester: string;
  items: LoanItemResponse[];
  pickupDeadline: string | null;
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
