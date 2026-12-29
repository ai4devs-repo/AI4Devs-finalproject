import { Injectable, computed, inject, signal } from '@angular/core';
import { Observable, catchError, finalize, firstValueFrom, map, of, shareReplay, tap } from 'rxjs';

import { ApiClient } from '../api/api-client';
import { AuthResponse, AuthUser, LoginRequest, UserResponse } from './models/auth.models';

/**
 * Estado de la sesión. El access token vive solo en memoria (signal): nunca en localStorage,
 * sessionStorage ni cookies. El refresh token viaja en una cookie HttpOnly que el código no lee.
 */
@Injectable({ providedIn: 'root' })
export class AuthService {
  private readonly api = inject(ApiClient);

  private readonly accessTokenState = signal<string | null>(null);
  private readonly userState = signal<AuthUser | null>(null);
  private readonly sessionExpiresAtState = signal<string | null>(null);
  private readonly sessionMessageState = signal<string | null>(null);
  private refreshInFlight: Observable<AuthResponse> | null = null;

  readonly user = this.userState.asReadonly();
  readonly role = computed(() => this.userState()?.role ?? null);
  readonly authenticated = computed(() => this.accessTokenState() !== null);
  readonly sessionExpiresAt = this.sessionExpiresAtState.asReadonly();
  /** Motivo del último cierre de sesión forzado, tal como llegó en `detail`. */
  readonly sessionMessage = this.sessionMessageState.asReadonly();

  accessToken(): string | null {
    return this.accessTokenState();
  }

  login(request: LoginRequest): Observable<AuthResponse> {
    return this.api
      .post<AuthResponse, LoginRequest>('/auth/login', request)
      .pipe(tap((response) => this.setSession(response)));
  }

  /** Renovación con la cookie; las llamadas simultáneas comparten una sola petición. */
  refresh(): Observable<AuthResponse> {
    if (!this.refreshInFlight) {
      this.refreshInFlight = this.api.post<AuthResponse, null>('/auth/refresh', null).pipe(
        tap((response) => this.setSession(response)),
        finalize(() => {
          this.refreshInFlight = null;
        }),
        shareReplay({ bufferSize: 1, refCount: false }),
      );
    }
    return this.refreshInFlight;
  }

  /** Restaura la sesión al arrancar; sin sesión válida queda anónimo sin lanzar error. */
  restoreSession(): Promise<void> {
    return firstValueFrom(
      this.refresh().pipe(
        map(() => undefined),
        catchError(() => of(undefined)),
      ),
    );
  }

  me(): Observable<UserResponse> {
    return this.api.get<UserResponse>('/auth/me');
  }

  /** Cierra la sesión en el servidor (idempotente) y limpia el estado local aunque falle. */
  logout(): Observable<void> {
    return this.api.post<void, null>('/auth/logout', null).pipe(
      catchError(() => of(undefined)),
      tap(() => this.clearSession()),
      map(() => undefined),
    );
  }

  /** Limpia la sesión solo en memoria; `message` explica por qué se cerró. */
  clearSession(message: string | null = null): void {
    this.accessTokenState.set(null);
    this.userState.set(null);
    this.sessionExpiresAtState.set(null);
    this.sessionMessageState.set(message);
  }

  consumeSessionMessage(): string | null {
    const message = this.sessionMessageState();
    this.sessionMessageState.set(null);
    return message;
  }

  private setSession(response: AuthResponse): void {
    this.accessTokenState.set(response.accessToken);
    this.userState.set(response.user);
    this.sessionExpiresAtState.set(response.sessionExpiresAt);
    this.sessionMessageState.set(null);
  }
}
