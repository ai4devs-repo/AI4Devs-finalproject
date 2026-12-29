import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';

import { ApiClient } from '../../core/api/api-client';
import { PageResponse } from '../../shared/models/page-response';
import {
  InboxFilters,
  LoanEligibilityResponse,
  LoanRejectionRequest,
  LoanRequest,
  LoanReturnRequest,
  LoanReturnResponse,
  LoanResponse,
  LoanSummaryResponse,
  MyLoansFilters,
} from './models/loan.models';

/** Llamadas HTTP de préstamos para el rol ESTUDIANTE (HU-04). */
@Injectable({ providedIn: 'root' })
export class LoanApiService {
  private readonly api = inject(ApiClient);

  create(request: LoanRequest): Observable<LoanResponse> {
    return this.api.post<LoanResponse, LoanRequest>('/loans', request);
  }

  listMine(
    filters: MyLoansFilters,
    page: number,
    size: number,
  ): Observable<PageResponse<LoanSummaryResponse>> {
    return this.api.get<PageResponse<LoanSummaryResponse>>('/loans/mine', {
      status: filters.status,
      page,
      size,
      sort: 'startDate,desc',
    });
  }

  getById(id: number): Observable<LoanResponse> {
    return this.api.get<LoanResponse>(`/loans/${id}`);
  }

  getEligibility(): Observable<LoanEligibilityResponse> {
    return this.api.get<LoanEligibilityResponse>('/loans/mine/eligibility');
  }

  /** Bandeja del ENCARGADO/ADMIN (HU-05a). */
  listInbox(
    filters: InboxFilters,
    page: number,
    size: number,
  ): Observable<PageResponse<LoanSummaryResponse>> {
    return this.api.get<PageResponse<LoanSummaryResponse>>('/loans', {
      status: filters.status,
      from: filters.from,
      to: filters.to,
      sort: filters.sort,
      page,
      size,
    });
  }

  approve(id: number): Observable<LoanResponse> {
    return this.api.post<LoanResponse, Record<string, never>>(`/loans/${id}/approval`, {});
  }

  reject(id: number, reason: string): Observable<LoanResponse> {
    return this.api.post<LoanResponse, LoanRejectionRequest>(`/loans/${id}/rejection`, { reason });
  }

  /** Registra la entrega de un préstamo APROBADO (HU-06); sin cuerpo. */
  deliver(id: number): Observable<LoanResponse> {
    return this.api.post<LoanResponse, Record<string, never>>(`/loans/${id}/delivery`, {});
  }

  /** Registra la devolución de un préstamo ENTREGADO o VENCIDO (HU-05c / PLAB-21). */
  returnLoan(id: number, body: LoanReturnRequest): Observable<LoanReturnResponse> {
    return this.api.post<LoanReturnResponse, LoanReturnRequest>(`/loans/${id}/return`, body);
  }
}
