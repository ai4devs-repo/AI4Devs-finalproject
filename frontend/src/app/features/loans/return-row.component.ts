import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  Injector,
  inject,
  input,
  output,
  signal,
} from '@angular/core';
import {
  FormArray,
  FormBuilder,
  FormControl,
  FormGroup,
  ReactiveFormsModule,
  Validators,
} from '@angular/forms';

import { AlertComponent } from '../../shared/ui/alert/alert.component';
import { focusFirstInvalid } from '../../shared/ui/a11y/focus-first-invalid';
import { LoanStatusBadgeComponent } from '../../shared/ui/badge/loan-status-badge.component';
import { formatIsoDate } from '../../shared/utils/institution-date';
import { formatInstant } from './inbox-loan-card.component';
import { LoanApiService } from './loan-api.service';
import {
  LoanReturnItem,
  LoanReturnLine,
  LoanReturnRequest,
  LoanReturnResponse,
  LoanSummaryResponse,
} from './models/loan.models';
import { ReturnError, toReturnError } from './return-errors';

const NOTES_MAX = 500;

type ItemForm = FormGroup<{
  good: FormControl<number | null>;
  defective: FormControl<number | null>;
  notes: FormControl<string | null>;
}>;

type Step = 'idle' | 'editing' | 'confirming';

@Component({
  // Excepción justificada (igual que la bandeja y las entregas): el selector de atributo
  // sobre <tr> conserva la semántica de tabla.
  // eslint-disable-next-line @angular-eslint/component-selector
  selector: 'tr[app-return-row]',
  imports: [AlertComponent, LoanStatusBadgeComponent, ReactiveFormsModule],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './return-row.component.scss',
  host: {
    '[attr.data-testid]': "'return-row-' + loan().id",
    '[attr.aria-label]': "'Préstamo ' + loan().id",
  },
  template: `
    @let l = loan();
    <th scope="row" class="cell-requester" data-label="Solicitante">
      <strong>Préstamo #{{ l.id }}</strong>
      <span class="requester" [attr.data-testid]="'return-requester-' + l.id">{{
        l.requester
      }}</span>
    </th>
    <td data-label="Equipos">
      <ul class="card-items" [attr.aria-label]="'Equipos del préstamo ' + l.id">
        @for (item of l.items; track item.equipmentId) {
          <li [attr.data-testid]="'return-item-' + l.id + '-' + item.equipmentId">
            {{ item.name }} x {{ item.quantity }}
          </li>
        }
      </ul>
    </td>
    <td data-label="Fecha fin" [attr.data-testid]="'return-end-date-' + l.id">
      {{ date(l.effectiveEndDate ?? l.endDate) }}
    </td>
    <td data-label="Estado">
      <app-loan-status-badge
        [status]="result()?.loan?.status ?? l.status"
        [attr.data-testid]="'return-status-' + l.id"
        [attr.data-status]="result()?.loan?.status ?? l.status"
      />
    </td>
    <td class="cell-actions" data-label="Acciones">
      <div class="stack">
        @if (result(); as done) {
          <app-alert tone="success" role="status" [attr.data-testid]="'return-done-' + l.id">
            Préstamo devuelto.
            @if (done.loan.returnedAt; as returnedAt) {
              <span [attr.data-testid]="'return-returned-at-' + l.id">
                Devuelto el {{ instant(returnedAt) }}
              </span>
            }
          </app-alert>
        } @else {
          @switch (step()) {
            @case ('idle') {
              <div class="cluster">
                <button
                  type="button"
                  class="btn-primary"
                  (click)="start()"
                  [attr.aria-label]="'Registrar devolución del préstamo ' + l.id"
                  [attr.data-testid]="'return-start-' + l.id"
                >
                  Registrar devolución
                </button>
              </div>
            }
            @case ('editing') {
              <form
                class="stack"
                [formGroup]="form"
                (ngSubmit)="review()"
                novalidate
                [attr.aria-label]="'Devolución del préstamo ' + l.id"
                [attr.data-testid]="'return-form-' + l.id"
              >
                <div formArrayName="items" class="stack">
                  @for (item of l.items; track item.equipmentId; let i = $index) {
                    <fieldset
                      class="item-fieldset stack"
                      [formGroupName]="i"
                      [attr.data-testid]="'return-fieldset-' + l.id + '-' + item.equipmentId"
                    >
                      <legend>{{ item.name }} (prestadas: {{ item.quantity }})</legend>
                      <div class="field">
                        <label [for]="fid('good', item.equipmentId)">Unidades en buen estado</label>
                        <input
                          type="number"
                          min="0"
                          step="1"
                          inputmode="numeric"
                          formControlName="good"
                          [id]="fid('good', item.equipmentId)"
                          [attr.aria-invalid]="
                            numberError(i, 'good') || sumError(i, item.quantity) ? 'true' : null
                          "
                          [attr.aria-describedby]="
                            numberError(i, 'good')
                              ? fid('good-error', item.equipmentId)
                              : sumError(i, item.quantity)
                                ? fid('sum-error', item.equipmentId)
                                : null
                          "
                          [attr.data-testid]="'return-good-' + l.id + '-' + item.equipmentId"
                        />
                        @if (numberError(i, 'good'); as msg) {
                          <p
                            class="field-error"
                            [id]="fid('good-error', item.equipmentId)"
                            [attr.data-testid]="
                              'return-good-error-' + l.id + '-' + item.equipmentId
                            "
                          >
                            {{ msg }}
                          </p>
                        }
                      </div>
                      <div class="field">
                        <label [for]="fid('defective', item.equipmentId)"
                          >Unidades con desperfectos</label
                        >
                        <input
                          type="number"
                          min="0"
                          step="1"
                          inputmode="numeric"
                          formControlName="defective"
                          [id]="fid('defective', item.equipmentId)"
                          [attr.aria-invalid]="numberError(i, 'defective') ? 'true' : null"
                          [attr.aria-describedby]="
                            numberError(i, 'defective')
                              ? fid('defective-error', item.equipmentId)
                              : null
                          "
                          [attr.data-testid]="'return-defective-' + l.id + '-' + item.equipmentId"
                        />
                        @if (numberError(i, 'defective'); as msg) {
                          <p
                            class="field-error"
                            [id]="fid('defective-error', item.equipmentId)"
                            [attr.data-testid]="
                              'return-defective-error-' + l.id + '-' + item.equipmentId
                            "
                          >
                            {{ msg }}
                          </p>
                        }
                      </div>
                      @if (sumError(i, item.quantity); as msg) {
                        <p
                          class="field-error"
                          role="alert"
                          [id]="fid('sum-error', item.equipmentId)"
                          [attr.data-testid]="'return-sum-error-' + l.id + '-' + item.equipmentId"
                        >
                          {{ msg }}
                        </p>
                      }
                      <div class="field">
                        <label [for]="fid('notes', item.equipmentId)"
                          >Observación de los desperfectos</label
                        >
                        <textarea
                          rows="2"
                          formControlName="notes"
                          [id]="fid('notes', item.equipmentId)"
                          [attr.maxlength]="notesMax"
                          [attr.aria-required]="hasDefects(i) ? 'true' : null"
                          [attr.aria-invalid]="notesError(i) ? 'true' : null"
                          [attr.aria-describedby]="
                            notesError(i) ? fid('notes-error', item.equipmentId) : null
                          "
                          [attr.data-testid]="'return-notes-' + l.id + '-' + item.equipmentId"
                        ></textarea>
                        @if (notesError(i); as msg) {
                          <p
                            class="field-error"
                            [id]="fid('notes-error', item.equipmentId)"
                            [attr.data-testid]="
                              'return-notes-error-' + l.id + '-' + item.equipmentId
                            "
                          >
                            {{ msg }}
                          </p>
                        }
                      </div>
                    </fieldset>
                  }
                </div>
                <div class="cluster">
                  <button
                    type="submit"
                    class="btn-primary"
                    [attr.data-testid]="'return-review-' + l.id"
                  >
                    Continuar
                  </button>
                  <button
                    type="button"
                    (click)="cancel()"
                    [attr.data-testid]="'return-cancel-' + l.id"
                  >
                    Cancelar
                  </button>
                </div>
              </form>
            }
            @case ('confirming') {
              <div
                class="stack"
                role="group"
                [attr.aria-label]="'Confirmar devolución del préstamo ' + l.id"
              >
                <p [attr.data-testid]="'return-prompt-' + l.id">
                  ¿Registrar la devolución del préstamo #{{ l.id }} de {{ l.requester }}?
                </p>
                <ul class="card-items" [attr.data-testid]="'return-summary-' + l.id">
                  @for (summary of summaryLines(); track summary) {
                    <li>{{ summary }}</li>
                  }
                </ul>
                <div class="cluster">
                  <button
                    type="button"
                    class="btn-primary"
                    (click)="confirm()"
                    [disabled]="busy()"
                    [attr.data-testid]="'return-confirm-' + l.id"
                  >
                    Confirmar devolución
                  </button>
                  <button
                    type="button"
                    (click)="back()"
                    [disabled]="busy()"
                    [attr.data-testid]="'return-back-' + l.id"
                  >
                    Volver
                  </button>
                </div>
              </div>
            }
          }
          @if (busy()) {
            <app-alert tone="info" role="status" [attr.data-testid]="'return-busy-' + l.id">
              Procesando...
            </app-alert>
          }
          @if (error(); as err) {
            <app-alert tone="error" role="alert" [attr.data-testid]="'return-error-' + l.id">
              <div class="stack alert-content">
                <p>{{ err.message }}</p>
                @if (err.details.length > 0) {
                  <ul class="errors" [attr.data-testid]="'return-error-details-' + l.id">
                    @for (detail of err.details; track detail) {
                      <li>{{ detail }}</li>
                    }
                  </ul>
                }
                @if (err.stale) {
                  <div>
                    <button
                      type="button"
                      (click)="refresh.emit()"
                      [attr.data-testid]="'return-refresh-' + l.id"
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
export class ReturnRowComponent {
  private readonly api = inject(LoanApiService);
  private readonly fb = inject(FormBuilder);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly injector = inject(Injector);

  readonly loan = input.required<LoanSummaryResponse>();
  /** Se emite cuando el estado cambió en el servidor y la lista debe recargarse. */
  readonly refresh = output<void>();
  /** Se emite tras devolver con éxito. */
  readonly returned = output<LoanReturnResponse>();

  readonly notesMax = NOTES_MAX;
  readonly step = signal<Step>('idle');
  readonly busy = signal(false);
  readonly submitted = signal(false);
  readonly error = signal<ReturnError | null>(null);
  readonly result = signal<LoanReturnResponse | null>(null);
  readonly summaryLines = signal<string[]>([]);

  form = this.fb.group({ items: this.fb.array<ItemForm>([]) });

  date(iso: string): string {
    return formatIsoDate(iso);
  }

  instant(iso: string): string {
    return formatInstant(iso);
  }

  fid(kind: string, equipmentId: number): string {
    return `return-${kind}-${this.loan().id}-${equipmentId}`;
  }

  start(): void {
    this.error.set(null);
    this.submitted.set(false);
    const items = this.fb.array<ItemForm>(
      this.loan().items.map((item) =>
        this.fb.group({
          good: this.fb.control<number | null>(item.quantity, [
            Validators.required,
            Validators.min(0),
            Validators.pattern(/^\d+$/),
          ]),
          defective: this.fb.control<number | null>(0, [
            Validators.required,
            Validators.min(0),
            Validators.pattern(/^\d+$/),
          ]),
          notes: this.fb.control<string | null>('', [Validators.maxLength(NOTES_MAX)]),
        }),
      ),
    );
    this.form = this.fb.group({ items });
    this.step.set('editing');
  }

  cancel(): void {
    this.error.set(null);
    this.step.set('idle');
  }

  back(): void {
    this.error.set(null);
    this.step.set('editing');
  }

  private group(index: number): FormGroup {
    return (this.form.controls.items as FormArray).at(index) as FormGroup;
  }

  private num(index: number, name: 'good' | 'defective'): number {
    const value = Number(this.group(index).get(name)?.value);
    return Number.isFinite(value) ? value : 0;
  }

  hasDefects(index: number): boolean {
    return this.group(index).get('defective')?.valid === true && this.num(index, 'defective') > 0;
  }

  private visible(index: number, name: string): boolean {
    const control = this.group(index).get(name);
    return this.submitted() || control?.touched === true;
  }

  numberError(index: number, name: 'good' | 'defective'): string | null {
    const control = this.group(index).get(name);
    if (!control || !control.invalid || !this.visible(index, name)) {
      return null;
    }
    return 'Indica un número entero de 0 o más';
  }

  sumError(index: number, borrowed: number): string | null {
    const good = this.group(index).get('good');
    const defective = this.group(index).get('defective');
    if (!good || !defective || good.invalid || defective.invalid) {
      return null;
    }
    if (!this.visible(index, 'good') && !this.visible(index, 'defective')) {
      return null;
    }
    const total = this.num(index, 'good') + this.num(index, 'defective');
    return total === borrowed
      ? null
      : `Las unidades indicadas no coinciden con las prestadas (deben sumar ${borrowed}, llevas ${total})`;
  }

  notesError(index: number): string | null {
    const notes = this.group(index).get('notes');
    if (!notes || (!this.visible(index, 'notes') && !this.submitted())) {
      return null;
    }
    if (notes.hasError('maxlength')) {
      return `La observación admite hasta ${NOTES_MAX} caracteres`;
    }
    if (this.hasDefects(index) && !(notes.value ?? '').trim()) {
      return 'La observación es obligatoria';
    }
    return null;
  }

  private isValid(): boolean {
    return this.loan().items.every(
      (item, i) =>
        !this.numberError(i, 'good') &&
        !this.numberError(i, 'defective') &&
        !this.sumError(i, item.quantity) &&
        !this.notesError(i) &&
        this.group(i).get('good')?.valid === true &&
        this.group(i).get('defective')?.valid === true,
    );
  }

  review(): void {
    this.submitted.set(true);
    this.form.markAllAsTouched();
    if (!this.isValid()) {
      focusFirstInvalid(this.host.nativeElement, this.injector);
      return;
    }
    this.summaryLines.set(
      this.loan().items.map((item, i) => {
        const defective = this.num(i, 'defective');
        return `${item.name}: ${this.num(i, 'good')} en buen estado, ${defective} con desperfectos`;
      }),
    );
    this.step.set('confirming');
  }

  private buildRequest(): LoanReturnRequest {
    const items: LoanReturnItem[] = this.loan().items.map((item, i) => {
      const lines: LoanReturnLine[] = [];
      const good = this.num(i, 'good');
      const defective = this.num(i, 'defective');
      if (good > 0) {
        lines.push({ condition: 'BUENO', quantity: good });
      }
      if (defective > 0) {
        lines.push({
          condition: 'CON_DESPERFECTOS',
          quantity: defective,
          notes: ((this.group(i).get('notes')?.value as string | null) ?? '').trim(),
        });
      }
      return { equipmentId: item.equipmentId, lines };
    });
    return { items };
  }

  confirm(): void {
    if (this.busy()) {
      return;
    }
    this.busy.set(true);
    this.error.set(null);
    this.api.returnLoan(this.loan().id, this.buildRequest()).subscribe({
      next: (response) => {
        this.busy.set(false);
        this.step.set('idle');
        this.result.set(response);
        this.returned.emit(response);
      },
      error: (err: unknown) => {
        this.busy.set(false);
        const mapped = toReturnError(err);
        this.error.set(mapped);
        if (!mapped.stale) {
          this.step.set('editing');
        }
      },
    });
  }
}
