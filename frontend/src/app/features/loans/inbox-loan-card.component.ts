import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  Injector,
  input,
  output,
  inject,
  signal,
} from '@angular/core';
import { FormBuilder, ReactiveFormsModule } from '@angular/forms';

import { LOAN_STATUS_LABELS } from '../../shared/models/loan-status';
import { focusFirstInvalid } from '../../shared/ui/a11y/focus-first-invalid';
import { AlertComponent } from '../../shared/ui/alert/alert.component';
import { LoanStatusBadgeComponent } from '../../shared/ui/badge/loan-status-badge.component';
import { INSTITUTION_TIME_ZONE, formatIsoDate } from '../../shared/utils/institution-date';
import { InboxActionError, toInboxActionError } from './inbox-errors';
import { LoanApiService } from './loan-api.service';
import { LoanResponse, LoanSummaryResponse } from './models/loan.models';

export const REASON_MIN = 10;
export const REASON_MAX = 250;

type Mode = 'idle' | 'confirm-approve' | 'reject';

/** Fecha y hora del instante ISO en la zona de la institución (dd/MM/yyyy, hh:mm a. m.). */
export function formatInstant(iso: string): string {
  const date = new Date(iso);
  if (Number.isNaN(date.getTime())) {
    return iso;
  }
  return new Intl.DateTimeFormat('es-CO', {
    timeZone: INSTITUTION_TIME_ZONE,
    dateStyle: 'short',
    timeStyle: 'short',
  }).format(date);
}

@Component({
  // Excepción justificada: la regla exige selector de elemento, pero un elemento personalizado entre
  // <tbody> y <td> rompe la semántica de tabla (HTML inválido, filas sin rol para lectores de pantalla).
  // El selector de atributo sobre <tr> conserva `table > tbody > tr` sin tocar la regla del proyecto.
  // eslint-disable-next-line @angular-eslint/component-selector
  selector: 'tr[app-inbox-loan-card]',
  imports: [ReactiveFormsModule, AlertComponent, LoanStatusBadgeComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './inbox-loan-card.component.scss',
  host: {
    '[attr.data-testid]': "'inbox-card-' + loan().id",
    '[attr.aria-label]': "'Solicitud ' + loan().id",
  },
  template: `
    @let l = loan();
    <th scope="row" class="cell-requester" data-label="Solicitante">
      <strong>Solicitud #{{ l.id }}</strong>
      <span class="requester" [attr.data-testid]="'inbox-requester-' + l.id">{{
        l.requester
      }}</span>
    </th>
    <td class="card-dates" data-label="Fechas" [attr.data-testid]="'inbox-dates-' + l.id">
      Del {{ date(l.startDate) }} al {{ date(l.endDate) }}
    </td>
    <td data-label="Equipos">
      <ul class="card-items" [attr.aria-label]="'Equipos de la solicitud ' + l.id">
        @for (item of l.items; track item.equipmentId) {
          <li [attr.data-testid]="'inbox-item-' + l.id + '-' + item.equipmentId">
            {{ item.name }} x {{ item.quantity }}
          </li>
        }
      </ul>
    </td>
    <td data-label="Estado">
      <app-loan-status-badge
        [status]="currentStatus()"
        [attr.data-testid]="'inbox-status-' + l.id"
        [attr.data-status]="currentStatus()"
      />
    </td>
    <td class="cell-actions" data-label="Acciones">
      <div class="stack">
        @if (result(); as done) {
          @if (done.status === 'APROBADO') {
            <app-alert tone="success" role="status" [attr.data-testid]="'inbox-approved-' + l.id">
              Solicitud aprobada.
              @if (approverName(done); as who) {
                <span [attr.data-testid]="'inbox-approver-' + l.id">
                  Aprobada por {{ who }}
                  @if (done.approvedAt) {
                    el {{ instant(done.approvedAt) }}
                  }
                </span>
              }
              @if (done.pickupDeadline) {
                <span [attr.data-testid]="'inbox-pickup-' + l.id">
                  Plazo de recogida: {{ instant(done.pickupDeadline) }}
                </span>
              }
            </app-alert>
          } @else {
            <app-alert tone="info" role="status" [attr.data-testid]="'inbox-rejected-' + l.id">
              Solicitud rechazada.
              @if (done.closureNote) {
                Motivo: {{ done.closureNote }}
              }
            </app-alert>
          }
        } @else if (l.status === 'SOLICITADO') {
          @switch (mode()) {
            @case ('confirm-approve') {
              <div
                class="stack"
                role="group"
                [attr.aria-label]="'Confirmar aprobación de la solicitud ' + l.id"
              >
                <p [attr.data-testid]="'inbox-approve-prompt-' + l.id">
                  ¿Aprobar la solicitud #{{ l.id }} de {{ l.requester }}?
                </p>
                <div class="cluster">
                  <button
                    type="button"
                    class="btn-primary"
                    (click)="approve()"
                    [disabled]="busy()"
                    [attr.data-testid]="'inbox-approve-confirm-' + l.id"
                  >
                    Confirmar aprobación
                  </button>
                  <button
                    type="button"
                    (click)="cancel()"
                    [disabled]="busy()"
                    [attr.data-testid]="'inbox-approve-cancel-' + l.id"
                  >
                    Cancelar
                  </button>
                </div>
              </div>
            }
            @case ('reject') {
              <form
                class="stack"
                [formGroup]="form"
                (ngSubmit)="reject()"
                novalidate
                [attr.aria-label]="'Rechazar la solicitud ' + l.id"
              >
                <div class="field">
                  <label [for]="'inbox-reason-' + l.id">Motivo del rechazo</label>
                  <textarea
                    [id]="'inbox-reason-' + l.id"
                    formControlName="reason"
                    rows="3"
                    [attr.maxlength]="reasonMax + 50"
                    [attr.aria-invalid]="showReasonError() ? 'true' : null"
                    [attr.aria-describedby]="
                      showReasonError() ? 'inbox-reason-error-' + l.id : null
                    "
                    [attr.data-testid]="'inbox-reason-' + l.id"
                  ></textarea>
                  @if (showReasonError()) {
                    <p
                      class="field-error"
                      role="alert"
                      [id]="'inbox-reason-error-' + l.id"
                      [attr.data-testid]="'inbox-reason-error-' + l.id"
                    >
                      {{ reasonErrorText() }}
                    </p>
                  }
                </div>
                <div class="cluster">
                  <button
                    type="submit"
                    [disabled]="busy()"
                    [attr.data-testid]="'inbox-reject-confirm-' + l.id"
                  >
                    Confirmar rechazo
                  </button>
                  <button
                    type="button"
                    (click)="cancel()"
                    [disabled]="busy()"
                    [attr.data-testid]="'inbox-reject-cancel-' + l.id"
                  >
                    Cancelar
                  </button>
                </div>
              </form>
            }
            @default {
              <div class="cluster">
                <button
                  type="button"
                  class="btn-primary"
                  (click)="startApprove()"
                  [attr.data-testid]="'inbox-approve-' + l.id"
                >
                  Aprobar
                </button>
                <button
                  type="button"
                  (click)="startReject()"
                  [attr.data-testid]="'inbox-reject-' + l.id"
                >
                  Rechazar
                </button>
              </div>
            }
          }
          @if (busy()) {
            <app-alert tone="info" role="status" [attr.data-testid]="'inbox-busy-' + l.id">
              Procesando...
            </app-alert>
          }
          @if (error(); as err) {
            <app-alert tone="error" role="alert" [attr.data-testid]="'inbox-error-' + l.id">
              <div class="stack alert-content">
                <p>{{ err.message }}</p>
                @if (err.shortages.length > 0) {
                  <ul [attr.data-testid]="'inbox-shortages-' + l.id">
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
                      [attr.data-testid]="'inbox-refresh-' + l.id"
                    >
                      Actualizar bandeja
                    </button>
                  </div>
                }
              </div>
            </app-alert>
          }
        } @else if (l.closureNote) {
          <p class="card-reason" [attr.data-testid]="'inbox-reason-text-' + l.id">
            Motivo: {{ l.closureNote }}
          </p>
        }
      </div>
    </td>
  `,
})
export class InboxLoanCardComponent {
  private readonly api = inject(LoanApiService);
  private readonly fb = inject(FormBuilder).nonNullable;
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly injector = inject(Injector);

  readonly loan = input.required<LoanSummaryResponse>();
  /** Se emite cuando el estado cambió en el servidor y la lista debe recargarse. */
  readonly refresh = output<void>();
  /** Se emite tras aprobar o rechazar con éxito. */
  readonly resolved = output<LoanResponse>();

  readonly labels = LOAN_STATUS_LABELS;
  readonly reasonMax = REASON_MAX;
  readonly mode = signal<Mode>('idle');
  readonly busy = signal(false);
  readonly error = signal<InboxActionError | null>(null);
  readonly result = signal<LoanResponse | null>(null);
  private readonly serverReasonError = signal<string | null>(null);

  readonly form = this.fb.group({
    reason: this.fb.control('', [
      (c) => {
        const len = String(c.value).trim().length;
        return len >= REASON_MIN && len <= REASON_MAX ? null : { length: true };
      },
    ]),
  });

  currentStatus(): LoanSummaryResponse['status'] {
    return this.result()?.status ?? this.loan().status;
  }

  date(iso: string): string {
    return formatIsoDate(iso);
  }

  instant(iso: string): string {
    return formatInstant(iso);
  }

  /** Quién aprobó, según el último paso a APROBADO del historial de estados. */
  approverName(loan: LoanResponse): string | null {
    const entry = [...(loan.statusHistory ?? [])].reverse().find((h) => h.toStatus === 'APROBADO');
    return entry?.changedBy ?? null;
  }

  startApprove(): void {
    this.error.set(null);
    this.mode.set('confirm-approve');
  }

  startReject(): void {
    this.error.set(null);
    this.mode.set('reject');
  }

  cancel(): void {
    this.error.set(null);
    this.serverReasonError.set(null);
    this.mode.set('idle');
  }

  showReasonError(): boolean {
    const control = this.form.controls.reason;
    return (
      this.serverReasonError() !== null || (control.invalid && (control.touched || control.dirty))
    );
  }

  reasonErrorText(): string {
    return (
      this.serverReasonError() ??
      `El motivo debe tener entre ${REASON_MIN} y ${REASON_MAX} caracteres`
    );
  }

  approve(): void {
    if (this.busy()) {
      return;
    }
    this.busy.set(true);
    this.error.set(null);
    this.api.approve(this.loan().id).subscribe({
      next: (response) => this.done(response),
      error: (err: unknown) => this.fail(err),
    });
  }

  reject(): void {
    this.form.controls.reason.markAsTouched();
    this.serverReasonError.set(null);
    if (this.busy() || this.form.invalid) {
      if (this.form.invalid) {
        focusFirstInvalid(this.host.nativeElement, this.injector);
      }
      return;
    }
    this.busy.set(true);
    this.error.set(null);
    this.api.reject(this.loan().id, this.form.controls.reason.value.trim()).subscribe({
      next: (response) => this.done(response),
      error: (err: unknown) => this.fail(err),
    });
  }

  private done(response: LoanResponse): void {
    this.busy.set(false);
    this.mode.set('idle');
    this.result.set(response);
    this.resolved.emit(response);
  }

  private fail(err: unknown): void {
    this.busy.set(false);
    const mapped = toInboxActionError(err);
    if (mapped.reasonError) {
      this.serverReasonError.set(mapped.reasonError);
      focusFirstInvalid(this.host.nativeElement, this.injector);
    } else {
      this.error.set(mapped);
    }
  }
}
