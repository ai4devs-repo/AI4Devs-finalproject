import { Injectable, inject } from '@angular/core';
import { Observable, shareReplay } from 'rxjs';

import { ApiClient } from '../../core/api/api-client';
import { PageResponse } from '../../shared/models/page-response';
import {
  CategoryResponse,
  EquipmentAvailabilityResponse,
  EquipmentRequest,
  EquipmentResponse,
  EquipmentSearchFilters,
} from './models/equipment.models';
import { EquipmentRetirementResponse } from './models/equipment-retirement.models';

/** Llamadas HTTP del catálogo y del inventario. */
@Injectable({ providedIn: 'root' })
export class EquipmentApiService {
  private readonly api = inject(ApiClient);
  private categories$?: Observable<CategoryResponse[]>;

  /** Las categorías se comparten durante la sesión (ADR 0001, 2.x). */
  listCategories(): Observable<CategoryResponse[]> {
    this.categories$ ??= this.api.get<CategoryResponse[]>('/categories').pipe(shareReplay(1));
    return this.categories$;
  }

  /** Permite reintentar tras un fallo de carga. */
  resetCategoriesCache(): void {
    this.categories$ = undefined;
  }

  /** Búsqueda con disponibilidad para un rango (HU-03); la usan los tres roles. */
  search(
    filters: EquipmentSearchFilters,
    page: number,
    size: number,
  ): Observable<PageResponse<EquipmentAvailabilityResponse>> {
    return this.api.get<PageResponse<EquipmentAvailabilityResponse>>('/equipment', {
      q: filters.q.trim(),
      categoryId: filters.categoryId,
      from: filters.from,
      to: filters.to,
      page,
      size,
      sort: 'name,asc',
    });
  }

  listInventory(page: number, size: number): Observable<PageResponse<EquipmentResponse>> {
    return this.api.get<PageResponse<EquipmentResponse>>('/equipment/inventory', {
      page,
      size,
      sort: 'name,asc',
    });
  }

  create(request: EquipmentRequest): Observable<EquipmentResponse> {
    return this.api.post<EquipmentResponse, EquipmentRequest>('/equipment', request);
  }

  update(id: number, request: EquipmentRequest): Observable<EquipmentResponse> {
    return this.api.put<EquipmentResponse, EquipmentRequest>(`/equipment/${id}`, request);
  }

  /** Baja lógica del equipo (ENCARGADO, ADMIN); rechaza las solicitudes pendientes. */
  retire(id: number): Observable<EquipmentRetirementResponse> {
    return this.api.delete<EquipmentRetirementResponse>(`/equipment/${id}`);
  }
}
