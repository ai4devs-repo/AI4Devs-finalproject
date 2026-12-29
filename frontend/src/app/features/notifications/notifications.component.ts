import { ChangeDetectionStrategy, Component, OnInit, inject, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule } from '@angular/forms';
import { Subscription } from 'rxjs';

import { ApiError } from '../../core/errors/api-error';
import { UnreadCountService } from '../../core/notifications/unread-count.service';
import { PageResponse } from '../../shared/models/page-response';
import { fallbackPageIndex } from '../../shared/utils/pagination';
import { AlertComponent } from '../../shared/ui/alert/alert.component';
import { IconComponent } from '../../shared/ui/icon/icon.component';
import { PagerComponent } from '../../shared/ui/pager/pager.component';
import { ScreenStateComponent } from '../../shared/ui/screen-state/screen-state.component';
import { formatIsoDate } from '../../shared/utils/institution-date';
import { NotificationApiService } from './notification-api.service';
import { NOTIFICATION_TITLES, NotificationResponse } from './models/notification.models';

const PAGE_SIZE = 20;

const DATE_TIME = new Intl.DateTimeFormat('es-CO', {
  timeZone: 'America/Bogota',
  dateStyle: 'short',
  timeStyle: 'short',
});

@Component({
  selector: 'app-notifications',
  imports: [
    ReactiveFormsModule,
    AlertComponent,
    IconComponent,
    PagerComponent,
    ScreenStateComponent,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './notifications.component.scss',
  template: `
    <section class="stack" data-testid="page-notifications" aria-labelledby="notifications-title">
      <header class="page-header">
        <h1 id="notifications-title">Alertas</h1>
      </header>

      <div class="field-check">
        <input
          id="notifications-unread-only"
          type="checkbox"
          [formControl]="unreadOnlyControl"
          data-testid="notifications-unread-only"
        />
        <label for="notifications-unread-only">Mostrar solo las no leídas</label>
      </div>

      @if (readError(); as message) {
        <app-alert tone="error" role="alert" data-testid="notifications-read-error">
          {{ message }}
        </app-alert>
      }

      @if (loading()) {
        <app-screen-state kind="loading" role="status" data-testid="notifications-loading">
          Cargando alertas...
        </app-screen-state>
      } @else if (error(); as message) {
        <app-screen-state kind="error" role="alert" data-testid="notifications-error">
          <p>{{ message }}</p>
          <button type="button" (click)="load()" data-testid="notifications-retry">
            Reintentar
          </button>
        </app-screen-state>
      } @else if (page(); as current) {
        @if (current.content.length === 0) {
          <app-screen-state kind="empty" data-testid="notifications-empty">
            @if (unreadOnlyControl.value) {
              No tienes alertas sin leer.
            } @else {
              No tienes alertas por ahora.
            }
          </app-screen-state>
        } @else {
          <ul class="notification-list" aria-label="Alertas" data-testid="notifications-list">
            @for (item of current.content; track item.id) {
              <li
                class="notification"
                [class.unread]="item.readAt === null"
                [attr.data-testid]="'notification-item-' + item.id"
                [attr.data-read]="item.readAt !== null"
              >
                <div class="notification-head">
                  <app-icon name="bell" size="sm" />
                  <h2>{{ title(item) }}</h2>
                  @if (item.readAt === null) {
                    <span class="unread-tag">No leída</span>
                  }
                </div>
                <p class="notification-meta">
                  Solicitud #{{ item.loanId }} de {{ item.requester }}. Del
                  {{ date(item.startDate) }} al {{ date(item.endDate) }}.
                </p>
                <ul
                  class="notification-items"
                  [attr.aria-label]="'Equipos de la solicitud ' + item.loanId"
                >
                  @for (line of item.items; track line.name) {
                    <li>{{ line.name }} x {{ line.quantity }}</li>
                  }
                </ul>
                @if (item.reason) {
                  <p class="notification-reason">Motivo: {{ item.reason }}</p>
                }
                <p class="notification-time">{{ dateTime(item.createdAt) }}</p>
                @if (item.readAt === null) {
                  <button
                    type="button"
                    (click)="markAsRead(item)"
                    [disabled]="marking() === item.id"
                    [attr.aria-label]="'Marcar como leída la alerta de la solicitud ' + item.loanId"
                    [attr.data-testid]="'notification-read-' + item.id"
                  >
                    <app-icon name="check" size="sm" />
                    Marcar como leída
                  </button>
                }
              </li>
            }
          </ul>
          <app-pager
            [page]="current.page"
            [totalPages]="current.totalPages"
            label="Paginación de alertas"
            testIdPrefix="notifications"
            (pageChange)="goTo($event)"
          />
        }
      }
    </section>
  `,
})
export class NotificationsComponent implements OnInit {
  private readonly api = inject(NotificationApiService);
  private readonly unread = inject(UnreadCountService);
  private readonly fb = inject(FormBuilder).nonNullable;

  readonly unreadOnlyControl = this.fb.control(false);

  readonly page = signal<PageResponse<NotificationResponse> | null>(null);
  readonly loading = signal(false);
  readonly error = signal<string | null>(null);
  readonly readError = signal<string | null>(null);
  readonly marking = signal<number | null>(null);

  private pageIndex = 0;
  private request?: Subscription;

  ngOnInit(): void {
    this.unreadOnlyControl.valueChanges.subscribe(() => {
      this.pageIndex = 0;
      this.load();
    });
    this.load();
  }

  title(item: NotificationResponse): string {
    return NOTIFICATION_TITLES[item.type] ?? 'Alerta';
  }

  date(isoDate: string): string {
    return formatIsoDate(isoDate);
  }

  dateTime(iso: string): string {
    const parsed = new Date(iso);
    return Number.isNaN(parsed.getTime()) ? iso : DATE_TIME.format(parsed);
  }

  goTo(index: number): void {
    this.pageIndex = Math.max(0, index);
    this.load();
  }

  load(): void {
    this.request?.unsubscribe();
    this.loading.set(true);
    this.error.set(null);
    this.request = this.api
      .list(this.unreadOnlyControl.value, this.pageIndex, PAGE_SIZE)
      .subscribe({
        next: (result) => {
          const fallback = fallbackPageIndex(result, this.pageIndex);
          if (fallback !== null) {
            this.pageIndex = fallback;
            this.load();
            return;
          }
          this.page.set(result);
          this.loading.set(false);
        },
        error: (err: unknown) => {
          this.loading.set(false);
          this.error.set(
            err instanceof ApiError ? err.message : 'No se pudieron cargar las alertas',
          );
        },
      });
  }

  markAsRead(item: NotificationResponse): void {
    if (this.marking() !== null) {
      return;
    }
    this.marking.set(item.id);
    this.readError.set(null);
    this.api.markAsRead(item.id).subscribe({
      next: () => {
        this.marking.set(null);
        this.unread.refresh();
        if (this.unreadOnlyControl.value) {
          this.load();
          return;
        }
        const readAt = new Date().toISOString();
        this.page.update((current) =>
          current
            ? {
                ...current,
                content: current.content.map((n) => (n.id === item.id ? { ...n, readAt } : n)),
              }
            : current,
        );
      },
      error: (err: unknown) => {
        this.marking.set(null);
        this.readError.set(
          err instanceof ApiError ? err.message : 'No se pudo marcar la alerta como leída',
        );
      },
    });
  }
}
