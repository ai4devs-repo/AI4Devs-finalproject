import { ChangeDetectionStrategy, Component, OnInit, inject, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule } from '@angular/forms';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { Subscription } from 'rxjs';

import { ApiError } from '../../core/errors/api-error';
import { LOAN_STATUSES, LOAN_STATUS_LABELS, LoanStatus } from '../../shared/models/loan-status';
import { PageResponse } from '../../shared/models/page-response';
import { fallbackPageIndex } from '../../shared/utils/pagination';
import { AlertComponent } from '../../shared/ui/alert/alert.component';
import { LoanStatusBadgeComponent } from '../../shared/ui/badge/loan-status-badge.component';
import { IconComponent } from '../../shared/ui/icon/icon.component';
import { PagerComponent } from '../../shared/ui/pager/pager.component';
import { ScreenStateComponent } from '../../shared/ui/screen-state/screen-state.component';
import { formatIsoDate } from '../../shared/utils/institution-date';
import { LoanApiService } from './loan-api.service';
import { LoanSummaryResponse } from './models/loan.models';

const PAGE_SIZE = 10;

/** Estados cuyo motivo (closureNote) se muestra al estudiante. */
const STATUSES_WITH_REASON: readonly LoanStatus[] = ['RECHAZADO', 'CANCELADO'];

/** Estados en los que la fecha fin pactada se destaca (el préstamo está en manos del estudiante). */
const STATUSES_WITH_END_DATE: readonly LoanStatus[] = ['ENTREGADO', 'VENCIDO'];

@Component({
  selector: 'app-my-requests',
  imports: [
    ReactiveFormsModule,
    RouterLink,
    AlertComponent,
    IconComponent,
    LoanStatusBadgeComponent,
    PagerComponent,
    ScreenStateComponent,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './my-requests.component.scss',
  template: `
    <section class="stack" data-testid="page-my-requests" aria-labelledby="my-requests-title">
      <header class="page-header">
        <h1 id="my-requests-title">Mis solicitudes</h1>
        <a class="btn btn-primary" routerLink="/catalog" data-testid="my-requests-new">
          <app-icon name="plus" size="sm" />
          Nueva solicitud
        </a>
      </header>

      @if (createdId(); as id) {
        <app-alert tone="success" role="status" data-testid="my-requests-created">
          Solicitud #{{ id }} creada. Quedó en estado Solicitado a la espera de aprobación.
        </app-alert>
      }

      <div class="field">
        <label for="my-requests-status">Filtrar por estado</label>
        <select
          id="my-requests-status"
          [formControl]="statusControl"
          data-testid="my-requests-status"
        >
          <option value="">Todos los estados</option>
          @for (status of statuses; track status) {
            <option [value]="status">{{ labels[status] }}</option>
          }
        </select>
      </div>

      @if (loading()) {
        <app-screen-state kind="loading" role="status" data-testid="my-requests-loading">
          Cargando solicitudes...
        </app-screen-state>
      } @else if (error(); as message) {
        <app-screen-state kind="error" role="alert" data-testid="my-requests-error">
          <p>{{ message }}</p>
          <button type="button" (click)="load()" data-testid="my-requests-retry">Reintentar</button>
        </app-screen-state>
      } @else if (page(); as current) {
        @if (current.content.length === 0) {
          <app-screen-state kind="empty" data-testid="my-requests-empty">
            @if (statusControl.value) {
              No tienes solicitudes con ese estado.
            } @else {
              Aún no tienes solicitudes. Busca un equipo en el catálogo para pedir tu primer
              préstamo.
            }
          </app-screen-state>
        } @else {
          <table
            class="table table-stack requests-table"
            aria-label="Mis solicitudes"
            data-testid="my-requests-list"
          >
            <thead>
              <tr>
                <th scope="col">Estado</th>
                <th scope="col">Fechas</th>
                <th scope="col">Equipos</th>
                <th scope="col">Motivo</th>
              </tr>
            </thead>
            <tbody>
              @for (loan of current.content; track loan.id) {
                <tr [attr.data-testid]="'loan-card-' + loan.id">
                  <th scope="row" data-label="Estado">
                    <div class="status-wrap">
                      <strong>Solicitud #{{ loan.id }}</strong>
                      <app-loan-status-badge
                        [status]="loan.status"
                        [attr.data-testid]="'loan-status-' + loan.id"
                        [attr.data-status]="loan.status"
                      />
                    </div>
                  </th>
                  <td data-label="Fechas">
                    <p class="request-dates" [attr.data-testid]="'loan-dates-' + loan.id">
                      Del {{ date(loan.startDate) }} al {{ date(loan.endDate) }}
                    </p>
                    @if (highlightsEnd(loan)) {
                      <p class="request-end" [attr.data-testid]="'loan-end-date-' + loan.id">
                        <app-icon name="calendar" size="sm" />
                        Fecha fin:
                        <strong>{{ date(loan.endDate) }}</strong>
                      </p>
                    }
                  </td>
                  <td data-label="Equipos">
                    <ul
                      class="request-items"
                      [attr.aria-label]="'Equipos de la solicitud ' + loan.id"
                    >
                      @for (item of loan.items; track item.equipmentId) {
                        <li [attr.data-testid]="'loan-item-' + loan.id + '-' + item.equipmentId">
                          {{ item.name }} x {{ item.quantity }}
                        </li>
                      }
                    </ul>
                  </td>
                  <td class="cell-reason" data-label="Motivo">
                    @if (reason(loan); as note) {
                      <p class="request-reason" [attr.data-testid]="'loan-reason-' + loan.id">
                        Motivo: {{ note }}
                      </p>
                    }
                  </td>
                </tr>
              }
            </tbody>
          </table>
          <app-pager
            [page]="current.page"
            [totalPages]="current.totalPages"
            label="Paginación de solicitudes"
            testIdPrefix="my-requests"
            (pageChange)="goTo($event)"
          />
        }
      }
    </section>
  `,
})
export class MyRequestsComponent implements OnInit {
  private readonly api = inject(LoanApiService);
  private readonly route = inject(ActivatedRoute);
  private readonly fb = inject(FormBuilder).nonNullable;

  readonly statuses = LOAN_STATUSES;
  readonly labels = LOAN_STATUS_LABELS;
  readonly statusControl = this.fb.control<LoanStatus | ''>('');

  readonly page = signal<PageResponse<LoanSummaryResponse> | null>(null);
  readonly loading = signal(false);
  readonly error = signal<string | null>(null);
  readonly createdId = signal<number | null>(null);

  private pageIndex = 0;
  private request?: Subscription;

  ngOnInit(): void {
    const created = Number(this.route.snapshot.queryParamMap.get('created'));
    this.createdId.set(Number.isInteger(created) && created > 0 ? created : null);
    this.statusControl.valueChanges.subscribe(() => {
      this.pageIndex = 0;
      this.load();
    });
    this.load();
  }

  date(isoDate: string): string {
    return formatIsoDate(isoDate);
  }

  highlightsEnd(loan: LoanSummaryResponse): boolean {
    return STATUSES_WITH_END_DATE.includes(loan.status);
  }

  reason(loan: LoanSummaryResponse): string | null {
    return STATUSES_WITH_REASON.includes(loan.status) && loan.closureNote ? loan.closureNote : null;
  }

  goTo(index: number): void {
    this.pageIndex = Math.max(0, index);
    this.load();
  }

  load(): void {
    this.request?.unsubscribe();
    this.loading.set(true);
    this.error.set(null);
    const status = this.statusControl.value;
    this.request = this.api
      .listMine({ status: status === '' ? null : status }, this.pageIndex, PAGE_SIZE)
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
            err instanceof ApiError ? err.message : 'No se pudieron cargar tus solicitudes',
          );
        },
      });
  }
}
