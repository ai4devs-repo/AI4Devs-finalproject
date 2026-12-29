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
  ReturnCondition,
  LoanSummaryResponse,
} from './models/loan.models';
import { ReturnError, toReturnError } from './return-errors';

const NOTES_MAX = 500;

type UnitKey = 'defective' | 'damaged' | 'lost';
type NotesKey = 'notes' | 'notesDamaged' | 'notesLost';

type ItemForm = FormGroup<
  Record<'good' | UnitKey, FormControl<number | null>> &
    Record<NotesKey, FormControl<string | null>>
>;

interface ReturnKind {
  key: UnitKey;
  notesKey: NotesKey;
  /** Sufijo de los ids y data-testid de la observación. */
  notesId: string;
  condition: ReturnCondition;
  label: string;
  notesLabel: string;
  summary: string;
}

const KINDS: readonly ReturnKind[] = [
  {
    key: 'defective',
    notesKey: 'notes',
    notesId: 'notes',
    condition: 'CON_DESPERFECTOS',
    label: 'Unidades con desperfectos',
    notesLabel: 'Observación de los desperfectos',
    summary: 'con desperfectos',
  },
  {
    key: 'damaged',
    notesKey: 'notesDamaged',
    notesId: 'notes-damaged',
    condition: 'DANADO',
    label: 'Unidades dañadas',
    notesLabel: 'Observación de las unidades dañadas',
    summary: 'dañadas',
  },
  {
    key: 'lost',
    notesKey: 'notesLost',
    notesId: 'notes-lost',
    condition: 'PERDIDO',
    label: 'Unidades perdidas',
    notesLabel: 'Observación de las unidades perdidas',
    summary: 'perdidas',
  },
];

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
          @if (done.affectedApprovedLoans.length > 0) {
            <app-alert tone="warning" role="status" [attr.data-testid]="'return-affected-' + l.id">
              <div class="stack alert-content">
                <p>
                  Con el inventario reducido, estos préstamos aprobados piden más unidades de las
                  que quedan. Revísalos con sus solicitantes.
                </p>
                <ul class="errors">
                  @for (a of done.affectedApprovedLoans; track a.id) {
                    <li [attr.data-testid]="'return-affected-loan-' + a.id">
                      Préstamo #{{ a.id }} de {{ a.requester }}, del {{ date(a.startDate) }} al
                      {{ date(a.endDate) }}: {{ affectedItems(a) }}
                    </li>
                  }
                </ul>
              </div>
            </app-alert>
          }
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
                      @for (k of kinds; track k.key) {
                        <div class="field">
                          <label [for]="fid(k.key, item.equipmentId)">{{ k.label }}</label>
                          <input
                            type="number"
                            min="0"
                            step="1"
                            inputmode="numeric"
                            [formControlName]="k.key"
                            [id]="fid(k.key, item.equipmentId)"
                            [attr.aria-invalid]="numberError(i, k.key) ? 'true' : null"
                            [attr.aria-describedby]="
                              numberError(i, k.key) ? fid(k.key + '-error', item.equipmentId) : null
                            "
                            [attr.data-testid]="
                              'return-' + k.key + '-' + l.id + '-' + item.equipmentId
                            "
                          />
                          @if (numberError(i, k.key); as msg) {
                            <p
                              class="field-error"
                              [id]="fid(k.key + '-error', item.equipmentId)"
                              [attr.data-testid]="
                                'return-' + k.key + '-error-' + l.id + '-' + item.equipmentId
                              "
                            >
                              {{ msg }}
                            </p>
                          }
                        </div>
                      }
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
                      @for (k of kinds; track k.key) {
                        <div class="field">
                          <label [for]="fid(k.notesId, item.equipmentId)">{{ k.notesLabel }}</label>
                          <textarea
                            rows="2"
                            [formControlName]="k.notesKey"
                            [id]="fid(k.notesId, item.equipmentId)"
                            [attr.maxlength]="notesMax"
                            [attr.aria-required]="hasUnits(i, k.key) ? 'true' : null"
                            [attr.aria-invalid]="notesError(i, k) ? 'true' : null"
                            [attr.aria-describedby]="
                              notesError(i, k) ? fid(k.notesId + '-error', item.equipmentId) : null
                            "
                            [attr.data-testid]="
                              'return-' + k.notesId + '-' + l.id + '-' + item.equipmentId
                            "
                          ></textarea>
                          @if (notesError(i, k); as msg) {
                            <p
                              class="field-error"
                              [id]="fid(k.notesId + '-error', item.equipmentId)"
                              [attr.data-testid]="
                                'return-' + k.notesId + '-error-' + l.id + '-' + item.equipmentId
                              "
                            >
                              {{ msg }}
                            </p>
                          }
                        </div>
                      }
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
                @if (reducesInventory()) {
                  <app-alert tone="warning" [attr.data-testid]="'return-inventory-warning-' + l.id">
                    Las unidades dañadas o perdidas se restan del inventario.
                  </app-alert>
                }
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
  readonly kinds = KINDS;
  readonly step = signal<Step>('idle');
  readonly busy = signal(false);
  readonly submitted = signal(false);
  readonly error = signal<ReturnError | null>(null);
  readonly result = signal<LoanReturnResponse | null>(null);
  readonly summaryLines = signal<string[]>([]);
  readonly reducesInventory = signal(false);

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
          defective: this.unitsControl(),
          damaged: this.unitsControl(),
          lost: this.unitsControl(),
          notes: this.notesControl(),
          notesDamaged: this.notesControl(),
          notesLost: this.notesControl(),
        }),
      ),
    );
    this.form = this.fb.group({ items });
    this.step.set('editing');
  }

  private unitsControl(): FormControl<number | null> {
    return this.fb.control<number | null>(0, [
      Validators.required,
      Validators.min(0),
      Validators.pattern(/^\d+$/),
    ]);
  }

  private notesControl(): FormControl<string | null> {
    return this.fb.control<string | null>('', [Validators.maxLength(NOTES_MAX)]);
  }

  affectedItems(loan: LoanSummaryResponse): string {
    return loan.items.map((i) => `${i.name} x ${i.quantity}`).join(', ');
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

  private num(index: number, name: 'good' | UnitKey): number {
    const value = Number(this.group(index).get(name)?.value);
    return Number.isFinite(value) ? value : 0;
  }

  hasUnits(index: number, key: UnitKey): boolean {
    return this.group(index).get(key)?.valid === true && this.num(index, key) > 0;
  }

  private visible(index: number, name: string): boolean {
    const control = this.group(index).get(name);
    return this.submitted() || control?.touched === true;
  }

  numberError(index: number, name: 'good' | UnitKey): string | null {
    const control = this.group(index).get(name);
    if (!control || !control.invalid || !this.visible(index, name)) {
      return null;
    }
    return 'Indica un número entero de 0 o más';
  }

  sumError(index: number, borrowed: number): string | null {
    const names: ('good' | UnitKey)[] = ['good', ...KINDS.map((k) => k.key)];
    if (names.some((n) => this.group(index).get(n)?.invalid !== false)) {
      return null;
    }
    if (!names.some((n) => this.visible(index, n))) {
      return null;
    }
    const total = names.reduce((sum, n) => sum + this.num(index, n), 0);
    return total === borrowed
      ? null
      : `Las unidades indicadas no coinciden con las prestadas (deben sumar ${borrowed}, llevas ${total})`;
  }

  notesError(index: number, kind: ReturnKind): string | null {
    const notes = this.group(index).get(kind.notesKey);
    if (!notes || (!this.visible(index, kind.notesKey) && !this.submitted())) {
      return null;
    }
    if (notes.hasError('maxlength')) {
      return `La observación admite hasta ${NOTES_MAX} caracteres`;
    }
    if (this.hasUnits(index, kind.key) && !(notes.value ?? '').trim()) {
      return 'La observación es obligatoria';
    }
    return null;
  }

  private isValid(): boolean {
    return this.loan().items.every(
      (item, i) =>
        !this.numberError(i, 'good') &&
        KINDS.every((k) => !this.numberError(i, k.key) && !this.notesError(i, k)) &&
        !this.sumError(i, item.quantity) &&
        ['good', ...KINDS.map((k) => k.key)].every((n) => this.group(i).get(n)?.valid === true),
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
        const parts = [`${this.num(i, 'good')} en buen estado`];
        for (const k of KINDS) {
          parts.push(`${this.num(i, k.key)} ${k.summary}`);
        }
        return `${item.name}: ${parts.join(', ')}`;
      }),
    );
    this.reducesInventory.set(
      this.loan().items.some((_, i) => this.num(i, 'damaged') + this.num(i, 'lost') > 0),
    );
    this.step.set('confirming');
  }

  private buildRequest(): LoanReturnRequest {
    const items: LoanReturnItem[] = this.loan().items.map((item, i) => {
      const lines: LoanReturnLine[] = [];
      const good = this.num(i, 'good');
      if (good > 0) {
        lines.push({ condition: 'BUENO', quantity: good });
      }
      for (const k of KINDS) {
        const quantity = this.num(i, k.key);
        if (quantity > 0) {
          lines.push({
            condition: k.condition,
            quantity,
            notes: ((this.group(i).get(k.notesKey)?.value as string | null) ?? '').trim(),
          });
        }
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
