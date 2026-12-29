import { ChangeDetectionStrategy, Component, OnInit, inject, signal } from '@angular/core';
import { Subscription } from 'rxjs';

import { ApiError } from '../../core/errors/api-error';
import { PageResponse } from '../../shared/models/page-response';
import { fallbackPageIndex } from '../../shared/utils/pagination';
import { PagerComponent } from '../../shared/ui/pager/pager.component';
import { ScreenStateComponent } from '../../shared/ui/screen-state/screen-state.component';
import { DeliveryRowComponent } from './delivery-row.component';
import { LoanApiService } from './loan-api.service';
import { LoanSummaryResponse } from './models/loan.models';

const PAGE_SIZE = 20;

/** Entrega de equipos (HU-06): préstamos APROBADOS listos para entregar. */
@Component({
  selector: 'app-deliveries',
  imports: [DeliveryRowComponent, PagerComponent, ScreenStateComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './deliveries.component.scss',
  template: `
    <section class="stack" data-testid="page-deliveries" aria-labelledby="deliveries-title">
      <header class="page-header">
        <h1 id="deliveries-title">Entregas</h1>
      </header>
      <div class="cluster">
        <button type="button" (click)="load()" data-testid="delivery-reload">Actualizar</button>
      </div>

      @if (loading()) {
        <app-screen-state kind="loading" role="status" data-testid="delivery-loading">
          Cargando préstamos aprobados...
        </app-screen-state>
      } @else if (error(); as message) {
        <app-screen-state kind="error" role="alert" data-testid="delivery-list-error">
          <p>{{ message }}</p>
          <button type="button" (click)="load()" data-testid="delivery-retry">Reintentar</button>
        </app-screen-state>
      } @else if (page(); as current) {
        @if (current.content.length === 0) {
          <app-screen-state kind="empty" data-testid="delivery-empty">
            No hay préstamos aprobados pendientes de entrega.
          </app-screen-state>
        } @else {
          <p class="total" data-testid="delivery-total">
            {{ current.totalElements }} préstamos aprobados
          </p>
          <table class="table table-stack" aria-label="Préstamos aprobados por entregar">
            <thead>
              <tr>
                <th scope="col">Solicitante</th>
                <th scope="col">Fechas</th>
                <th scope="col">Equipos</th>
                <th scope="col">Plazo de recogida</th>
                <th scope="col">Estado</th>
                <th scope="col">Acciones</th>
              </tr>
            </thead>
            <tbody data-testid="delivery-list">
              @for (loan of current.content; track loan.id) {
                <tr app-delivery-row [loan]="loan" (refresh)="load()"></tr>
              }
            </tbody>
          </table>
          <app-pager
            [page]="current.page"
            [totalPages]="current.totalPages"
            label="Paginación de entregas"
            testIdPrefix="delivery"
            (pageChange)="goTo($event)"
          />
        }
      }
    </section>
  `,
})
export class DeliveriesComponent implements OnInit {
  private readonly api = inject(LoanApiService);

  readonly page = signal<PageResponse<LoanSummaryResponse> | null>(null);
  readonly loading = signal(false);
  readonly error = signal<string | null>(null);

  private pageIndex = 0;
  private request?: Subscription;

  ngOnInit(): void {
    this.load();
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
      .listInbox(
        { status: 'APROBADO', from: null, to: null, sort: 'startDate' },
        this.pageIndex,
        PAGE_SIZE,
      )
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
            err instanceof ApiError ? err.message : 'No se pudo cargar los préstamos aprobados',
          );
        },
      });
  }
}
