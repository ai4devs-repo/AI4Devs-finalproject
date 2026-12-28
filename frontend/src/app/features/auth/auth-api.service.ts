import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';

import { ApiClient } from '../../core/api/api-client';
import { RegisterRequest, RegisterResponse } from './models/register.models';

/** Llamadas HTTP públicas de autenticación. La sesión la gestiona AuthService (PLAB-50). */
@Injectable({ providedIn: 'root' })
export class AuthApiService {
  private readonly api = inject(ApiClient);

  register(request: RegisterRequest): Observable<RegisterResponse> {
    return this.api.post<RegisterResponse, RegisterRequest>('/auth/register', request);
  }
}
