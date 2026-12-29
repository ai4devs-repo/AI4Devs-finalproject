import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  Injector,
  OnInit,
  inject,
  signal,
} from '@angular/core';
import { FormBuilder, ReactiveFormsModule } from '@angular/forms';
import { Subscription } from 'rxjs';

import { ApiError } from '../../core/errors/api-error';
import { LOAN_STATUSES, LOAN_STATUS_LABELS } from '../../shared/models/loan-status';
import { LoanStatus } from '../../shared/models/loan-status';
import { PageResponse } from '../../shared/models/page-response';
import { fallbackPageIndex } from '../../shared/utils/pagination';
import { focusFirstInvalid } from '../../shared/ui/a11y/focus-first-invalid';
import { AlertComponent } from '../../shared/ui/alert/alert.component';
import { PagerComponent } from '../../shared/ui/pager/pager.component';
import { ScreenStateComponent } from '../../shared/ui/screen-state/screen-state.component';
import { isIsoDate } from '../../shared/utils/institution-date';
import { InboxLoanCardComponent } from './inbox-loan-card.component';
import { LoanApiService } from './loan-api.service';
import { InboxSort, LoanSummaryResponse } from './models/loan.models';

const PAGE_SIZE = 20;

@Component({
  selector: 'app-inbox',
  imports: [
    ReactiveFormsModule,
    AlertComponent,
    InboxLoanCardComponent,
    PagerComponent,
    ScreenStateComponent,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './inbox.component.scss',
  template: `
    <section class="stack" data-testid="page-inbox" aria-labelledby="inbox-title">
      <header class="page-header">
        <h1 id="inbox-title">Bandeja de solicitudes</h1>
      </header>

      <form class="card stack" [formGroup]="filters" (ngSubmit)="applyFilters()" novalidate>
        <div class="filters">
          <div class="field">
            <label for="inbox-status">Estado</label>
            <select id="inbox-status" formControlName="status" data-testid="inbox-status">
              @for (status of statuses; track status) {
                <option [value]="status">{{ labels[status] }}</option>
              }
            </select>
          </div>
          <div class="field">
            <label for="inbox-from">Inicio desde</label>
            <input id="inbox-from" type="date" formControlName="from" data-testid="inbox-from" />
          </div>
          <div class="field">
            <label for="inbox-to">Inicio hasta</label>
            <input
              id="inbox-to"
              type="date"
              formControlName="to"
              [attr.aria-invalid]="rangeInvalid() ? 'true' : null"
              [attr.aria-describedby]="rangeInvalid() ? 'inbox-range-error' : null"
              data-testid="inbox-to"
            />
          </div>
          <div class="field">
            <label for="inbox-sort">Ordenar por</label>
            <select id="inbox-sort" formControlName="sort" data-testid="inbox-sort">
              <option value="startDate">Fecha de inicio</option>
              <option value="createdAt">Fecha de solicitud</option>
            </select>
          </div>
        </div>
        @if (rangeInvalid()) {
          <app-alert
            id="inbox-range-error"
            tone="error"
            role="alert"
            data-testid="inbox-range-error"
          >
            La fecha final no puede ser anterior a la inicial
          </app-alert>
        }
        <div class="cluster">
          <button type="submit" data-testid="inbox-apply">Filtrar</button>
          <button type="button" (click)="load()" data-testid="inbox-refresh">Actualizar</button>
        </div>
      </form>

      @if (loading()) {
        <app-screen-state kind="loading" role="status" data-testid="inbox-loading">
          Cargando solicitudes...
        </app-screen-state>
      } @else if (error(); as message) {
        <app-screen-state kind="error" role="alert" data-testid="inbox-error">
          <p>{{ message }}</p>
          <button type="button" (click)="load()" data-testid="inbox-retry">Reintentar</button>
        </app-screen-state>
      } @else if (page(); as current) {
        @if (current.content.length === 0) {
          <app-screen-state kind="empty" data-testid="inbox-empty">
            No hay solicitudes en estado {{ labels[filters.controls.status.value] }} con esos
            filtros.
          </app-screen-state>
        } @else {
          <p class="total" data-testid="inbox-total">{{ current.totalElements }} solicitudes</p>
          <table class="table table-stack inbox-table" aria-label="Solicitudes">
            <thead>
              <tr>
                <th scope="col">Solicitante</th>
                <th scope="col">Fechas</th>
                <th scope="col">Equipos</th>
                <th scope="col">Estado</th>
                <th scope="col">Acciones</th>
              </tr>
            </thead>
            <tbody data-testid="inbox-list">
              @for (loan of current.content; track loan.id) {
                <tr app-inbox-loan-card [loan]="loan" (refresh)="load()"></tr>
              }
            </tbody>
          </table>
          <app-pager
            [page]="current.page"
            [totalPages]="current.totalPages"
            label="Paginación de la bandeja"
            testIdPrefix="inbox"
            (pageChange)="goTo($event)"
          />
        }
      }
    </section>
  `,
})
export class InboxComponent implements OnInit {
  private readonly api = inject(LoanApiService);
  private readonly fb = inject(FormBuilder).nonNullable;
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly injector = inject(Injector);

  readonly statuses = LOAN_STATUSES;
  readonly labels = LOAN_STATUS_LABELS;
  readonly filters = this.fb.group({
    status: this.fb.control<LoanStatus>('SOLICITADO'),
    from: this.fb.control(''),
    to: this.fb.control(''),
    sort: this.fb.control<InboxSort>('startDate'),
  });

  readonly page = signal<PageResponse<LoanSummaryResponse> | null>(null);
  readonly loading = signal(false);
  readonly error = signal<string | null>(null);
  readonly rangeInvalid = signal(false);

  private pageIndex = 0;
  private request?: Subscription;

  ngOnInit(): void {
    this.load();
  }

  applyFilters(): void {
    const { from, to } = this.filters.getRawValue();
    this.rangeInvalid.set(isIsoDate(from) && isIsoDate(to) && to < from);
    if (this.rangeInvalid()) {
      focusFirstInvalid(this.host.nativeElement, this.injector);
      return;
    }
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
    const value = this.filters.getRawValue();
    this.request = this.api
      .listInbox(
        {
          status: value.status,
          from: value.from || null,
          to: value.to || null,
          sort: value.sort,
        },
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
            err instanceof ApiError ? err.message : 'No se pudo cargar la bandeja de solicitudes',
          );
        },
      });
  }
}
