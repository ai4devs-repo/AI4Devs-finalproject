import {
  ChangeDetectionStrategy,
  Component,
  inject,
  input,
  output,
  signal,
} from '@angular/core';

import { AlertComponent } from '../../shared/ui/alert/alert.component';
import { LoanStatusBadgeComponent } from '../../shared/ui/badge/loan-status-badge.component';
import { formatIsoDate } from '../../shared/utils/institution-date';
import { DeliveryError, toDeliveryError } from './delivery-errors';
import { formatInstant } from './inbox-loan-card.component';
import { LoanApiService } from './loan-api.service';
import { LoanResponse, LoanSummaryResponse } from './models/loan.models';

@Component({
  // Excepción justificada (igual que la bandeja): un elemento personalizado entre <tbody> y <td>
  // rompe la semántica de tabla; el selector de atributo sobre <tr> la conserva.
  // eslint-disable-next-line @angular-eslint/component-selector
  selector: 'tr[app-delivery-row]',
  imports: [AlertComponent, LoanStatusBadgeComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './delivery-row.component.scss',
  host: {
    '[attr.data-testid]': "'delivery-row-' + loan().id",
    '[attr.aria-label]': "'Préstamo ' + loan().id",
  },
  template: `
    @let l = loan();
    <th scope="row" class="cell-requester" data-label="Solicitante">
      <strong>Préstamo #{{ l.id }}</strong>
      <span class="requester" [attr.data-testid]="'delivery-requester-' + l.id">{{
        l.requester
      }}</span>
    </th>
    <td class="card-dates" data-label="Fechas" [attr.data-testid]="'delivery-dates-' + l.id">
      Del {{ date(l.startDate) }} al {{ date(l.endDate) }}
    </td>
    <td data-label="Equipos">
      <ul class="card-items" [attr.aria-label]="'Equipos del préstamo ' + l.id">
        @for (item of l.items; track item.equipmentId) {
          <li [attr.data-testid]="'delivery-item-' + l.id + '-' + item.equipmentId">
            {{ item.name }} x {{ item.quantity }}
          </li>
        }
      </ul>
    </td>
    <td data-label="Plazo de recogida" [attr.data-testid]="'delivery-pickup-' + l.id">
      @if (l.pickupDeadline; as deadline) {
        {{ instant(deadline) }}
      } @else {
        <span class="muted">No disponible</span>
      }
    </td>
    <td data-label="Estado">
      <app-loan-status-badge
        [status]="result()?.status ?? l.status"
        [attr.data-testid]="'delivery-status-' + l.id"
        [attr.data-status]="result()?.status ?? l.status"
      />
    </td>
    <td class="cell-actions" data-label="Acciones">
      <div class="stack">
        @if (result(); as done) {
          <app-alert tone="success" role="status" [attr.data-testid]="'delivery-done-' + l.id">
            Préstamo entregado.
            @if (done.deliveredAt) {
              <span [attr.data-testid]="'delivery-delivered-at-' + l.id">
                Entregado el {{ instant(done.deliveredAt) }}
              </span>
            }
            @if (done.effectiveEndDate) {
              <span [attr.data-testid]="'delivery-effective-end-' + l.id">
                Fecha fin efectiva: {{ date(done.effectiveEndDate) }}
              </span>
            }
          </app-alert>
        } @else {
          @if (confirming()) {
            <div
              class="stack"
              role="group"
              [attr.aria-label]="'Confirmar entrega del préstamo ' + l.id"
            >
              <p [attr.data-testid]="'delivery-prompt-' + l.id">
                ¿Entregar el préstamo #{{ l.id }} a {{ l.requester }}?
              </p>
              <div class="cluster">
                <button
                  type="button"
                  class="btn-primary"
                  (click)="deliver()"
                  [disabled]="busy()"
                  [attr.data-testid]="'delivery-confirm-' + l.id"
                >
                  Confirmar entrega
                </button>
                <button
                  type="button"
                  (click)="cancel()"
                  [disabled]="busy()"
                  [attr.data-testid]="'delivery-cancel-' + l.id"
                >
                  Cancelar
                </button>
              </div>
            </div>
          } @else {
            <div class="cluster">
              <button
                type="button"
                class="btn-primary"
                (click)="start()"
                [attr.aria-label]="'Entregar el préstamo ' + l.id"
                [attr.data-testid]="'delivery-deliver-' + l.id"
              >
                Entregar
              </button>
            </div>
          }
          @if (busy()) {
            <app-alert tone="info" role="status" [attr.data-testid]="'delivery-busy-' + l.id">
              Procesando...
            </app-alert>
          }
          @if (error(); as err) {
            <app-alert tone="error" role="alert" [attr.data-testid]="'delivery-error-' + l.id">
              <div class="stack alert-content">
                <p>{{ err.message }}</p>
                @if (err.shortages.length > 0) {
                  <ul [attr.data-testid]="'delivery-shortages-' + l.id">
                    @for (line of err.shortages; track line) {
                      <li>{{ line }}</li>
                    }
                  </ul>
                }
                @if (err.stale) {
                  <div>
                    <button
                      type="button"
                      (click)="refresh.emit()"
                      [attr.data-testid]="'delivery-refresh-' + l.id"
                    >
                      Actualizar lista
                    </button>
                  </div>
                }
              </div>
            </app-alert>
          }
        }
      </div>
    </td>
  `,
})
export class DeliveryRowComponent {
  private readonly api = inject(LoanApiService);

  readonly loan = input.required<LoanSummaryResponse>();
  /** Se emite cuando el estado cambió en el servidor y la lista debe recargarse. */
  readonly refresh = output<void>();
  /** Se emite tras entregar con éxito. */
  readonly delivered = output<LoanResponse>();

  readonly confirming = signal(false);
  readonly busy = signal(false);
  readonly error = signal<DeliveryError | null>(null);
  readonly result = signal<LoanResponse | null>(null);
  date(iso: string): string {
    return formatIsoDate(iso);
  }

  instant(iso: string): string {
    return formatInstant(iso);
  }

  start(): void {
    this.error.set(null);
    this.confirming.set(true);
  }

  cancel(): void {
    this.error.set(null);
    this.confirming.set(false);
  }

  deliver(): void {
    if (this.busy()) {
      return;
    }
    this.busy.set(true);
    this.error.set(null);
    this.api.deliver(this.loan().id).subscribe({
      next: (response) => {
        this.busy.set(false);
        this.confirming.set(false);
        this.result.set(response);
        this.delivered.emit(response);
      },
      error: (err: unknown) => {
        this.busy.set(false);
        this.error.set(toDeliveryError(err));
      },
    });
  }
}
