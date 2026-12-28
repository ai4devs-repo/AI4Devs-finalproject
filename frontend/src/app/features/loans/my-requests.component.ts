import { ChangeDetectionStrategy, Component, OnInit, inject, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule } from '@angular/forms';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { Subscription } from 'rxjs';

import { ApiError } from '../../core/errors/api-error';
import { LOAN_STATUSES, LOAN_STATUS_LABELS, LoanStatus } from '../../shared/models/loan-status';
import { PageResponse } from '../../shared/models/page-response';
import { formatIsoDate } from '../../shared/utils/institution-date';
import { LoanApiService } from './loan-api.service';
import { LoanSummaryResponse } from './models/loan.models';

const PAGE_SIZE = 10;

/** Estados cuyo motivo (closureNote) se muestra al estudiante. */
const STATUSES_WITH_REASON: readonly LoanStatus[] = ['RECHAZADO', 'CANCELADO'];

@Component({
  selector: 'app-my-requests',
  imports: [ReactiveFormsModule, RouterLink],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <section data-testid="page-my-requests" aria-labelledby="my-requests-title">
      <h2 id="my-requests-title">Mis solicitudes</h2>

      @if (createdId(); as id) {
        <p role="status" data-testid="my-requests-created">
          Solicitud #{{ id }} creada. Quedó en estado Solicitado a la espera de aprobación.
        </p>
      }

      <a routerLink="/catalog" data-testid="my-requests-new">Nueva solicitud</a>

      <div>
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
        <p role="status" data-testid="my-requests-loading">Cargando solicitudes...</p>
      } @else if (error(); as message) {
        <div role="alert" data-testid="my-requests-error">
          <p>{{ message }}</p>
          <button type="button" (click)="load()" data-testid="my-requests-retry">Reintentar</button>
        </div>
      } @else if (page(); as current) {
        @if (current.content.length === 0) {
          <p data-testid="my-requests-empty">
            @if (statusControl.value) {
              No tienes solicitudes con ese estado.
            } @else {
              Aún no tienes solicitudes. Busca un equipo en el catálogo para pedir tu primer
              préstamo.
            }
          </p>
        } @else {
          <ul aria-label="Mis solicitudes" data-testid="my-requests-list">
            @for (loan of current.content; track loan.id) {
              <li [attr.data-testid]="'loan-card-' + loan.id">
                <p>
                  <strong>Solicitud #{{ loan.id }}</strong>
                  <span
                    [attr.data-testid]="'loan-status-' + loan.id"
                    [attr.data-status]="loan.status"
                    [class]="'chip chip-' + loan.status.toLowerCase()"
                  >
                    {{ labels[loan.status] }}
                  </span>
                </p>
                <p [attr.data-testid]="'loan-dates-' + loan.id">
                  Del {{ date(loan.startDate) }} al {{ date(loan.endDate) }}
                </p>
                <ul [attr.aria-label]="'Equipos de la solicitud ' + loan.id">
                  @for (item of loan.items; track item.equipmentId) {
                    <li [attr.data-testid]="'loan-item-' + loan.id + '-' + item.equipmentId">
                      {{ item.name }} x {{ item.quantity }}
                    </li>
                  }
                </ul>
                @if (reason(loan); as note) {
                  <p [attr.data-testid]="'loan-reason-' + loan.id">Motivo: {{ note }}</p>
                }
              </li>
            }
          </ul>
          <nav aria-label="Paginación de solicitudes" data-testid="my-requests-pager">
            <button
              type="button"
              (click)="goTo(current.page - 1)"
              [disabled]="current.page <= 0"
              data-testid="my-requests-prev"
            >
              Anterior
            </button>
            <span data-testid="my-requests-page-info">
              Página {{ current.page + 1 }} de {{ current.totalPages }}
            </span>
            <button
              type="button"
              (click)="goTo(current.page + 1)"
              [disabled]="current.page + 1 >= current.totalPages"
              data-testid="my-requests-next"
            >
              Siguiente
            </button>
          </nav>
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
