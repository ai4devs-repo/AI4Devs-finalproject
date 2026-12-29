import { DOCUMENT } from '@angular/common';
import { Injectable, effect, inject, signal, untracked } from '@angular/core';
import { Subscription } from 'rxjs';

import { ApiClient } from '../api/api-client';
import { backgroundContext } from '../api/background-request';
import { AuthService } from '../auth/auth.service';

export const UNREAD_POLL_INTERVAL_MS = 60_000;

interface UnreadCountResponse {
  count: number;
}

/**
 * Conteo de alertas sin leer. Consulta al iniciar sesión, al marcar una alerta como leída
 * (`refresh`) y cada 60 s mientras la pestaña está visible, en segundo plano.
 */
@Injectable({ providedIn: 'root' })
export class UnreadCountService {
  private readonly api = inject(ApiClient);
  private readonly auth = inject(AuthService);
  private readonly document = inject(DOCUMENT);

  private readonly countState = signal(0);
  readonly count = this.countState.asReadonly();

  private timer: ReturnType<typeof setInterval> | null = null;
  private request?: Subscription;
  private readonly onVisibility = (): void => {
    if (!this.document.hidden) {
      this.poll();
    }
  };

  constructor() {
    effect(() => {
      const authenticated = this.auth.authenticated();
      untracked(() => (authenticated ? this.start() : this.stop()));
    });
  }

  /** Consulta inmediata (inicio de sesión, tras marcar como leída). */
  refresh(): void {
    this.fetch(false);
  }

  private start(): void {
    this.stop();
    this.refresh();
    this.timer = setInterval(() => {
      if (!this.document.hidden) {
        this.poll();
      }
    }, UNREAD_POLL_INTERVAL_MS);
    this.document.addEventListener('visibilitychange', this.onVisibility);
  }

  private stop(): void {
    if (this.timer !== null) {
      clearInterval(this.timer);
      this.timer = null;
    }
    this.document.removeEventListener('visibilitychange', this.onVisibility);
    this.request?.unsubscribe();
    this.countState.set(0);
  }

  private poll(): void {
    this.fetch(true);
  }

  private fetch(background: boolean): void {
    this.request?.unsubscribe();
    this.request = this.api
      .get<UnreadCountResponse>(
        '/notifications/unread-count',
        undefined,
        background ? backgroundContext() : undefined,
      )
      .subscribe({
        next: (response) => this.countState.set(Math.max(0, response.count)),
        // Un fallo del conteo no interrumpe al usuario: se conserva el último valor.
        error: () => undefined,
      });
  }
}
