import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';

import { ApiClient } from '../../core/api/api-client';
import { PageResponse } from '../../shared/models/page-response';
import { NotificationResponse } from './models/notification.models';

/** Llamadas HTTP de alertas (PLAB-16). Las alertas son siempre las del usuario autenticado. */
@Injectable({ providedIn: 'root' })
export class NotificationApiService {
  private readonly api = inject(ApiClient);

  list(
    unreadOnly: boolean,
    page: number,
    size: number,
  ): Observable<PageResponse<NotificationResponse>> {
    return this.api.get<PageResponse<NotificationResponse>>('/notifications', {
      unreadOnly: unreadOnly ? true : undefined,
      page,
      size,
    });
  }

  markAsRead(id: number): Observable<void> {
    return this.api.post<void, null>(`/notifications/${id}/read`, null);
  }
}
