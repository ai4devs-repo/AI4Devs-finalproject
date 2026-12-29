import { ChangeDetectionStrategy, Component, OnInit, inject, signal } from '@angular/core';
import { Subscription } from 'rxjs';

import { ApiError } from '../../core/errors/api-error';
import { LoanStatus } from '../../shared/models/loan-status';
import { PageResponse } from '../../shared/models/page-response';
import { fallbackPageIndex } from '../../shared/utils/pagination';
import { PagerComponent } from '../../shared/ui/pager/pager.component';
import { ScreenStateComponent } from '../../shared/ui/screen-state/screen-state.component';
import { LoanApiService } from './loan-api.service';
import { LoanSummaryResponse } from './models/loan.models';
import { ReturnRowComponent } from './return-row.component';

const PAGE_SIZE = 20;

export type ReturnStatusFilter = Extract<LoanStatus, 'ENTREGADO' | 'VENCIDO'>;

/** Devoluciones (PLAB-21): préstamos ENTREGADO o VENCIDO pendientes de devolver. */
@Component({
  selector: 'app-returns',
  imports: [PagerComponent, ReturnRowComponent, ScreenStateComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './returns.component.scss',
  template: `
    <section class="stack" data-testid="page-returns" aria-labelledby="returns-title">
      <header class="page-header">
        <h1 id="returns-title">Devoluciones</h1>
      </header>
      <div class="cluster">
        <div class="field">
          <label for="return-status">Estado</label>
          <select
            id="return-status"
            data-testid="return-status-filter"
            [value]="status()"
            (change)="setStatus($event)"
          >
            <option value="ENTREGADO">Entregados</option>
            <option value="VENCIDO">Vencidos</option>
          </select>
        </div>
        <button type="button" (click)="load()" data-testid="return-reload">Actualizar</button>
      </div>

      @if (loading()) {
        <app-screen-state kind="loading" role="status" data-testid="return-loading">
          Cargando préstamos...
        </app-screen-state>
      } @else if (error(); as message) {
        <app-screen-state kind="error" role="alert" data-testid="return-list-error">
          <p>{{ message }}</p>
          <button type="button" (click)="load()" data-testid="return-retry">Reintentar</button>
        </app-screen-state>
      } @else if (page(); as current) {
        @if (current.content.length === 0) {
          <app-screen-state kind="empty" data-testid="return-empty">
            No hay préstamos {{ status() === 'VENCIDO' ? 'vencidos' : 'entregados' }} pendientes de
            devolución.
          </app-screen-state>
        } @else {
          <p class="total" data-testid="return-total">
            {{ current.totalElements }} préstamos pendientes de devolución
          </p>
          <table class="table table-stack" aria-label="Préstamos pendientes de devolución">
            <thead>
              <tr>
                <th scope="col">Solicitante</th>
                <th scope="col">Equipos</th>
                <th scope="col">Fecha fin</th>
                <th scope="col">Estado</th>
                <th scope="col">Acciones</th>
              </tr>
            </thead>
            <tbody data-testid="return-list">
              @for (loan of current.content; track loan.id) {
                <tr app-return-row [loan]="loan" (refresh)="load()"></tr>
              }
            </tbody>
          </table>
          <app-pager
            [page]="current.page"
            [totalPages]="current.totalPages"
            label="Paginación de devoluciones"
            testIdPrefix="return"
            (pageChange)="goTo($event)"
          />
        }
      }
    </section>
  `,
})
export class ReturnsComponent implements OnInit {
  private readonly api = inject(LoanApiService);

  readonly page = signal<PageResponse<LoanSummaryResponse> | null>(null);
  readonly loading = signal(false);
  readonly error = signal<string | null>(null);
  readonly status = signal<ReturnStatusFilter>('ENTREGADO');

  private pageIndex = 0;
  private request?: Subscription;

  ngOnInit(): void {
    this.load();
  }

  setStatus(event: Event): void {
    const value = (event.target as HTMLSelectElement).value;
    this.status.set(value === 'VENCIDO' ? 'VENCIDO' : 'ENTREGADO');
    this.pageIndex = 0;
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
        { status: this.status(), from: null, to: null, sort: 'startDate' },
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
          this.error.set(err instanceof ApiError ? err.message : 'No se pudo cargar los préstamos');
        },
      });
  }
}
