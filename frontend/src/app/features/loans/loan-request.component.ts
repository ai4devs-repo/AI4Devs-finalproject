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
import { ActivatedRoute, Router, RouterLink } from '@angular/router';

import { ApiError } from '../../core/errors/api-error';
import { focusFirstInvalid } from '../../shared/ui/a11y/focus-first-invalid';
import { AlertComponent } from '../../shared/ui/alert/alert.component';
import { IconComponent } from '../../shared/ui/icon/icon.component';
import { ScreenStateComponent } from '../../shared/ui/screen-state/screen-state.component';
import { isIsoDate, todayInInstitution } from '../../shared/utils/institution-date';
import { EquipmentApiService } from '../catalog/equipment-api.service';
import { EquipmentAvailabilityResponse } from '../catalog/models/equipment.models';
import { RANGE_MESSAGES, validateRange } from '../catalog/search.component';
import { LoanApiService } from './loan-api.service';
import { LoanItemRequest, LoanRequest } from './models/loan.models';

const SEARCH_SIZE = 6;
// Máximo que admite GET /api/equipment; si el equipo no está en la primera página se recorren las siguientes.
const PRELOAD_SIZE = 50;

export const LOAN_REQUEST_MESSAGES = {
  minQuantity: 'La cantidad debe ser al menos 1',
  emptyCart: 'Agrega al menos un equipo a la solicitud',
  insufficientUnits: 'Unidades insuficientes',
  unexpected: 'No se pudo enviar la solicitud. Inténtalo de nuevo',
  rangeForSearch: 'Elige un rango de fechas válido para consultar la disponibilidad',
  searchFailed: 'No se pudo consultar el catálogo',
  preloadMissing: 'El equipo elegido no está disponible para este rango. Busca otro equipo',
} as const;

/** Equipo del carrito; `available` es la disponibilidad informativa al agregarlo. */
export interface CartRow {
  equipmentId: number;
  name: string;
  available: number | null;
}

@Component({
  selector: 'app-loan-request',
  imports: [ReactiveFormsModule, RouterLink, AlertComponent, IconComponent, ScreenStateComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './loan-request.component.scss',
  template: `
    <section class="stack" data-testid="page-loan-request" aria-labelledby="loan-request-title">
      <h1 id="loan-request-title">Solicitar préstamo</h1>

      @if (eligibilityWarning(); as warning) {
        <app-alert tone="warning" role="status" data-testid="loan-request-warning">
          {{ warning }}
        </app-alert>
      }

      <app-alert tone="info" data-testid="loan-request-conditions">
        <ul class="conditions" aria-label="Condiciones de la solicitud">
          <li data-testid="loan-condition-range">{{ rangeCondition }}</li>
          @if (loanLimit(); as limit) {
            <li data-testid="loan-condition-limit">Máximo {{ limit }} préstamos en curso</li>
          }
        </ul>
      </app-alert>

      <form
        class="stack"
        [formGroup]="form"
        (ngSubmit)="submit()"
        novalidate
        data-testid="loan-request-form"
      >
        <div class="form-grid dates">
          <div class="field">
            <label for="loan-start">Fecha de inicio</label>
            <input
              id="loan-start"
              type="date"
              formControlName="startDate"
              data-testid="loan-start"
              [attr.aria-invalid]="fieldError('startDate') ? 'true' : null"
              [attr.aria-describedby]="fieldError('startDate') ? 'loan-start-error' : null"
            />
            @if (fieldError('startDate'); as message) {
              <p
                id="loan-start-error"
                class="field-error"
                role="alert"
                data-testid="loan-start-error"
              >
                <app-icon name="alert-circle" size="sm" />{{ message }}
              </p>
            }
          </div>

          <div class="field">
            <label for="loan-end">Fecha de fin</label>
            <input
              id="loan-end"
              type="date"
              formControlName="endDate"
              data-testid="loan-end"
              [attr.aria-invalid]="fieldError('endDate') ? 'true' : null"
              [attr.aria-describedby]="fieldError('endDate') ? 'loan-end-error' : null"
            />
            @if (fieldError('endDate'); as message) {
              <p id="loan-end-error" class="field-error" role="alert" data-testid="loan-end-error">
                <app-icon name="alert-circle" size="sm" />{{ message }}
              </p>
            }
          </div>
        </div>

        <section class="card stack" aria-labelledby="loan-add-title" data-testid="loan-add">
          <h2 id="loan-add-title">Agregar otro equipo</h2>
          <div class="field">
            <label for="loan-add-q">Buscar equipo por nombre</label>
            <input
              id="loan-add-q"
              type="search"
              [formControl]="searchControl"
              maxlength="120"
              data-testid="loan-add-q"
              [attr.aria-invalid]="cartError() ? 'true' : null"
              [attr.aria-describedby]="cartError() ? 'loan-cart-error' : null"
              (keydown.enter)="$event.preventDefault(); searchEquipment()"
            />
          </div>
          <div class="cluster">
            <button
              type="button"
              (click)="searchEquipment()"
              [disabled]="searching()"
              data-testid="loan-add-search"
            >
              <app-icon name="search" size="sm" />
              Buscar
            </button>
            <a class="btn" routerLink="/catalog" data-testid="loan-add-catalog">
              Ver el catálogo completo
            </a>
          </div>

          @if (searching()) {
            <app-screen-state kind="loading" role="status" data-testid="loan-add-loading">
              Buscando equipos...
            </app-screen-state>
          } @else if (searchError(); as message) {
            <app-screen-state kind="error" role="alert" data-testid="loan-add-error">
              <p>{{ message }}</p>
              <button type="button" (click)="searchEquipment()" data-testid="loan-add-retry">
                Reintentar
              </button>
            </app-screen-state>
          } @else if (results(); as list) {
            @if (list.length === 0) {
              <app-screen-state kind="empty" data-testid="loan-add-empty">
                No se encontraron equipos con ese nombre.
              </app-screen-state>
            } @else {
              <ul
                class="rows"
                aria-label="Resultados de la búsqueda"
                data-testid="loan-add-results"
              >
                @for (item of list; track item.id) {
                  <li class="row" [attr.data-testid]="'add-result-' + item.id">
                    <span class="row-text">
                      {{ item.name }} ({{ item.availableUnits }} disponibles)
                    </span>
                    <button
                      type="button"
                      (click)="add(item)"
                      [disabled]="inCart(item.id) || !isLendable(item)"
                      [attr.aria-label]="'Agregar ' + item.name"
                      [attr.data-testid]="'add-button-' + item.id"
                    >
                      @if (inCart(item.id)) {
                        <app-icon name="check" size="sm" />
                      } @else {
                        <app-icon name="plus" size="sm" />
                      }
                      {{ inCart(item.id) ? 'Agregado' : 'Agregar' }}
                    </button>
                  </li>
                }
              </ul>
            }
          }
        </section>

        <fieldset class="stack">
          <legend>Equipos solicitados</legend>
          @if (preloading()) {
            <app-screen-state kind="loading" role="status" data-testid="loan-cart-loading">
              Cargando equipo...
            </app-screen-state>
          }
          @if (preloadError(); as message) {
            <app-alert tone="error" role="alert" data-testid="loan-cart-preload-error">
              {{ message }}
            </app-alert>
          }
          @if (cart().length === 0) {
            <app-screen-state kind="empty" data-testid="loan-cart-empty">
              Aún no has agregado equipos.
            </app-screen-state>
          } @else {
            <ul class="rows" aria-label="Carrito de la solicitud" data-testid="loan-cart">
              @for (row of cart(); track row.equipmentId; let i = $index) {
                <li class="row cart-row" [attr.data-testid]="'cart-item-' + row.equipmentId">
                  <div class="cart-info">
                    <span
                      class="cart-name"
                      [attr.data-testid]="'cart-item-name-' + row.equipmentId"
                    >
                      {{ row.name }}
                    </span>
                    @if (row.available !== null) {
                      <span
                        class="cart-available"
                        [attr.data-testid]="'cart-item-available-' + row.equipmentId"
                      >
                        ({{ row.available }} disponibles)
                      </span>
                    }
                  </div>
                  <div class="field cart-qty">
                    <label [for]="'cart-qty-' + row.equipmentId">
                      Cantidad de {{ row.name }}
                    </label>
                    <input
                      [id]="'cart-qty-' + row.equipmentId"
                      type="number"
                      step="1"
                      [formControl]="quantityControl(i)"
                      [attr.data-testid]="'cart-qty-' + row.equipmentId"
                      [attr.aria-invalid]="itemError(row.equipmentId) ? 'true' : null"
                      [attr.aria-describedby]="
                        itemError(row.equipmentId) ? 'cart-error-' + row.equipmentId : null
                      "
                    />
                  </div>
                  <button
                    type="button"
                    class="cart-remove"
                    (click)="remove(i)"
                    [attr.aria-label]="'Quitar ' + row.name"
                    [attr.data-testid]="'cart-remove-' + row.equipmentId"
                  >
                    Quitar
                  </button>
                  @if (itemError(row.equipmentId); as message) {
                    <p
                      class="field-error cart-error"
                      role="alert"
                      [id]="'cart-error-' + row.equipmentId"
                      [attr.data-testid]="'cart-error-' + row.equipmentId"
                    >
                      <app-icon name="alert-circle" size="sm" />{{ message }}
                    </p>
                  }
                </li>
              }
            </ul>
          }
          @if (cartError(); as message) {
            <p id="loan-cart-error" class="field-error" role="alert" data-testid="loan-cart-error">
              <app-icon name="alert-circle" size="sm" />{{ message }}
            </p>
          }
        </fieldset>

        @if (formError(); as message) {
          <app-alert
            tone="error"
            role="alert"
            data-testid="loan-request-error"
            [attr.data-code]="formErrorCode()"
          >
            <p>{{ message }}</p>
            @if (
              formErrorCode() === 'LOAN_LIMIT_REACHED' || formErrorCode() === 'OVERDUE_LOAN_PENDING'
            ) {
              <a routerLink="/loans/mine" data-testid="loan-request-view-mine">
                Ver mis solicitudes
              </a>
            }
          </app-alert>
        }

        <div class="cluster actions">
          <button
            type="submit"
            class="btn-primary"
            [disabled]="submitting()"
            data-testid="loan-submit"
          >
            {{ submitting() ? 'Enviando...' : 'Enviar solicitud' }}
          </button>
          <a class="btn" routerLink="/loans/mine" data-testid="loan-cancel">Cancelar</a>
        </div>
      </form>
    </section>
  `,
})
export class LoanRequestComponent implements OnInit {
  private readonly loans = inject(LoanApiService);
  private readonly equipment = inject(EquipmentApiService);
  private readonly router = inject(Router);
  private readonly route = inject(ActivatedRoute);
  private readonly fb = inject(FormBuilder).nonNullable;
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly injector = inject(Injector);

  protected readonly rangeCondition = RANGE_MESSAGES.tooLong;

  readonly form = this.fb.group({
    startDate: [todayInInstitution()],
    endDate: [todayInInstitution()],
    quantities: this.fb.array<number | null>([]),
  });
  readonly searchControl = this.fb.control('');

  readonly cart = signal<CartRow[]>([]);
  readonly submitting = signal(false);
  readonly fieldErrors = signal<{ startDate?: string; endDate?: string }>({});
  readonly itemErrors = signal<Record<number, string>>({});
  readonly cartError = signal<string | null>(null);
  readonly formError = signal<string | null>(null);
  readonly formErrorCode = signal<string | null>(null);
  readonly eligibilityWarning = signal<string | null>(null);
  readonly loanLimit = signal<number | null>(null);
  readonly preloading = signal(false);
  readonly preloadError = signal<string | null>(null);

  readonly results = signal<EquipmentAvailabilityResponse[] | null>(null);
  readonly searching = signal(false);
  readonly searchError = signal<string | null>(null);

  ngOnInit(): void {
    const params = this.route.snapshot.queryParamMap;
    const from = params.get('from');
    const to = params.get('to');
    this.form.patchValue({
      startDate: isIsoDate(from) ? from : todayInInstitution(),
      endDate: isIsoDate(to) ? to : isIsoDate(from) ? from : todayInInstitution(),
    });
    this.form.valueChanges.subscribe(() => {
      this.fieldErrors.set({});
      this.formError.set(null);
      this.formErrorCode.set(null);
    });

    const equipmentId = Number(params.get('equipmentId'));
    if (Number.isInteger(equipmentId) && equipmentId > 0) {
      this.preload(equipmentId);
    }
    this.loadEligibility();
  }

  quantityControl(index: number) {
    return this.form.controls.quantities.at(index);
  }

  fieldError(field: 'startDate' | 'endDate'): string | null {
    return this.fieldErrors()[field] ?? null;
  }

  itemError(equipmentId: number): string | null {
    return this.itemErrors()[equipmentId] ?? null;
  }

  inCart(equipmentId: number): boolean {
    return this.cart().some((row) => row.equipmentId === equipmentId);
  }

  isLendable(item: EquipmentAvailabilityResponse): boolean {
    return item.status === 'DISPONIBLE' && item.availableUnits > 0;
  }

  add(item: EquipmentAvailabilityResponse): void {
    if (this.inCart(item.id)) {
      return;
    }
    this.cart.update((rows) => [
      ...rows,
      { equipmentId: item.id, name: item.name, available: item.availableUnits },
    ]);
    this.form.controls.quantities.push(this.fb.control<number | null>(1));
    this.cartError.set(null);
  }

  remove(index: number): void {
    const row = this.cart()[index];
    if (!row) {
      return;
    }
    this.cart.update((rows) => rows.filter((_, i) => i !== index));
    this.form.controls.quantities.removeAt(index);
    this.itemErrors.update((errors) =>
      Object.fromEntries(Object.entries(errors).filter(([id]) => Number(id) !== row.equipmentId)),
    );
  }

  searchEquipment(): void {
    const { startDate, endDate } = this.form.getRawValue();
    if (Object.keys(validateRange(startDate, endDate, todayInInstitution())).length > 0) {
      this.results.set(null);
      this.searchError.set(LOAN_REQUEST_MESSAGES.rangeForSearch);
      return;
    }
    this.searching.set(true);
    this.searchError.set(null);
    this.equipment
      .search(
        { q: this.searchControl.value, categoryId: null, from: startDate, to: endDate },
        0,
        SEARCH_SIZE,
      )
      .subscribe({
        next: (page) => {
          this.results.set(page.content);
          this.searching.set(false);
        },
        error: (err: unknown) => {
          this.searching.set(false);
          this.searchError.set(
            err instanceof ApiError ? err.message : LOAN_REQUEST_MESSAGES.searchFailed,
          );
        },
      });
  }

  submit(): void {
    if (this.submitting()) {
      return;
    }
    const raw = this.form.getRawValue();
    const rangeErrors = validateRange(raw.startDate, raw.endDate, todayInInstitution());
    const fieldErrors = { startDate: rangeErrors.from, endDate: rangeErrors.to };
    const itemErrors: Record<number, string> = {};
    this.cart().forEach((row, i) => {
      const quantity = raw.quantities[i];
      if (quantity === null || !Number.isInteger(quantity) || quantity < 1) {
        itemErrors[row.equipmentId] = LOAN_REQUEST_MESSAGES.minQuantity;
      }
    });
    const cartError = this.cart().length === 0 ? LOAN_REQUEST_MESSAGES.emptyCart : null;

    this.fieldErrors.set(fieldErrors);
    this.itemErrors.set(itemErrors);
    this.cartError.set(cartError);
    this.formError.set(null);
    this.formErrorCode.set(null);
    if (
      fieldErrors.startDate ||
      fieldErrors.endDate ||
      cartError ||
      Object.keys(itemErrors).length > 0
    ) {
      focusFirstInvalid(this.host.nativeElement, this.injector);
      return;
    }

    const items: LoanItemRequest[] = this.cart().map((row, i) => ({
      equipmentId: row.equipmentId,
      quantity: Number(raw.quantities[i]),
    }));
    const request: LoanRequest = { startDate: raw.startDate, endDate: raw.endDate, items };
    this.submitting.set(true);
    this.loans.create(request).subscribe({
      next: (loan) => {
        this.submitting.set(false);
        void this.router.navigate(['/loans/mine'], { queryParams: { created: loan.id } });
      },
      error: (err: unknown) => {
        this.submitting.set(false);
        this.handleError(err);
        focusFirstInvalid(this.host.nativeElement, this.injector);
      },
    });
  }

  private handleError(err: unknown): void {
    if (!(err instanceof ApiError)) {
      this.formError.set(LOAN_REQUEST_MESSAGES.unexpected);
      return;
    }
    const fields: { startDate?: string; endDate?: string } = {};
    const items: Record<number, string> = {};
    let general: string | null = null;

    for (const fieldError of err.fieldErrors) {
      const quantityMatch = /^items\[(\d+)\]\.quantity$/.exec(fieldError.field);
      if (fieldError.field === 'startDate' || fieldError.field === 'endDate') {
        fields[fieldError.field] ??= fieldError.message;
      } else if (quantityMatch) {
        const row = this.cart()[Number(quantityMatch[1])];
        if (row) {
          items[row.equipmentId] ??= fieldError.message;
        }
      } else {
        general ??= fieldError.message;
      }
    }

    if (err.code === 'INSUFFICIENT_UNITS') {
      for (const item of err.items) {
        const available = item.available;
        const requested = item.requested === undefined ? '' : ` Pediste ${item.requested}.`;
        items[item.equipmentId] =
          `${LOAN_REQUEST_MESSAGES.insufficientUnits}.${requested} Disponibles: ${available}.`;
      }
    }

    const hasFieldDetail = Object.keys(fields).length > 0 || Object.keys(items).length > 0;
    this.fieldErrors.set(fields);
    this.itemErrors.set(items);
    if (general !== null || !hasFieldDetail) {
      this.formError.set(general ?? err.message);
      this.formErrorCode.set(err.code);
    } else if (err.code === 'INSUFFICIENT_UNITS') {
      this.formError.set(err.message);
      this.formErrorCode.set(err.code);
    }
  }

  private preload(equipmentId: number): void {
    const { startDate, endDate } = this.form.getRawValue();
    if (Object.keys(validateRange(startDate, endDate, todayInInstitution())).length > 0) {
      return;
    }
    this.preloading.set(true);
    this.findPreloaded(equipmentId, startDate, endDate, 0);
  }

  /** Busca el equipo por id recorriendo el catálogo página a página (la API no filtra por id). */
  private findPreloaded(equipmentId: number, from: string, to: string, pageIndex: number): void {
    this.equipment
      .search({ q: '', categoryId: null, from, to }, pageIndex, PRELOAD_SIZE)
      .subscribe({
        next: (page) => {
          const found = page.content.find((item) => item.id === equipmentId);
          if (!found && pageIndex + 1 < page.totalPages) {
            this.findPreloaded(equipmentId, from, to, pageIndex + 1);
            return;
          }
          this.preloading.set(false);
          if (found && this.isLendable(found)) {
            this.add(found);
          } else {
            this.preloadError.set(LOAN_REQUEST_MESSAGES.preloadMissing);
          }
        },
        error: () => {
          this.preloading.set(false);
          this.preloadError.set(LOAN_REQUEST_MESSAGES.searchFailed);
        },
      });
  }

  /** Aviso informativo; la decisión final la toma el servidor al enviar. */
  private loadEligibility(): void {
    this.loans.getEligibility().subscribe({
      next: (eligibility) => {
        this.loanLimit.set(eligibility.limit);
        if (eligibility.hasOverdueLoan) {
          this.eligibilityWarning.set('Tienes un préstamo vencido pendiente de devolución');
        } else if (eligibility.inProgressCount >= eligibility.limit) {
          this.eligibilityWarning.set(`Ya tienes ${eligibility.limit} préstamos en curso`);
        }
      },
      error: () => undefined,
    });
  }
}
