import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  Injector,
  OnInit,
  computed,
  inject,
  signal,
} from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { FormBuilder, ReactiveFormsModule } from '@angular/forms';
import { RouterLink } from '@angular/router';

import { AuthService } from '../../core/auth/auth.service';
import { ApiError } from '../../core/errors/api-error';
import { PageResponse } from '../../shared/models/page-response';
import { AlertComponent } from '../../shared/ui/alert/alert.component';
import { EquipmentStateBadgeComponent } from '../../shared/ui/badge/equipment-state-badge.component';
import { IconComponent } from '../../shared/ui/icon/icon.component';
import { PagerComponent } from '../../shared/ui/pager/pager.component';
import { ScreenStateComponent } from '../../shared/ui/screen-state/screen-state.component';
import { UnitsIndicatorComponent } from '../../shared/ui/units-indicator/units-indicator.component';
import { focusFirstInvalid } from '../../shared/ui/a11y/focus-first-invalid';
import { diffInDays, todayInInstitution } from '../../shared/utils/institution-date';
import { EquipmentApiService } from './equipment-api.service';
import {
  CategoryResponse,
  EquipmentAvailabilityResponse,
  EquipmentSearchFilters,
} from './models/equipment.models';

const PAGE_SIZE = 12;
const MAX_RANGE_DAYS = 7;

export type RangeField = 'q' | 'categoryId' | 'from' | 'to';
export type FieldErrors = Partial<Record<RangeField, string>>;

export const RANGE_MESSAGES = {
  endBeforeStart: 'La fecha fin no puede ser anterior a la fecha inicio',
  startInPast: 'La fecha de inicio no puede ser anterior a hoy',
  tooLong: 'El rango máximo es de 7 días',
  fromRequired: 'Ingresa la fecha de inicio',
  toRequired: 'Ingresa la fecha de fin',
} as const;

/** Valida el rango según HU-03 (RN-03.5). Cada error va al campo que indica el plan técnico. */
export function validateRange(from: string, to: string, today: string): FieldErrors {
  const errors: FieldErrors = {};
  if (!from) {
    errors.from = RANGE_MESSAGES.fromRequired;
  }
  if (!to) {
    errors.to = RANGE_MESSAGES.toRequired;
  }
  if (!from || !to) {
    return errors;
  }
  if (from < today) {
    errors.from = RANGE_MESSAGES.startInPast;
  }
  const days = diffInDays(from, to);
  if (days === null) {
    return errors;
  }
  if (days < 0) {
    errors.to = RANGE_MESSAGES.endBeforeStart;
  } else if (days + 1 > MAX_RANGE_DAYS) {
    errors.to = RANGE_MESSAGES.tooLong;
  }
  return errors;
}

@Component({
  selector: 'app-search',
  imports: [
    ReactiveFormsModule,
    RouterLink,
    IconComponent,
    AlertComponent,
    ScreenStateComponent,
    EquipmentStateBadgeComponent,
    UnitsIndicatorComponent,
    PagerComponent,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './search.component.scss',
  template: `
    <section class="stack" data-testid="page-search" aria-labelledby="search-title">
      <h1 id="search-title">Catálogo de equipos</h1>

      <form
        class="search-form"
        [formGroup]="form"
        (ngSubmit)="submit()"
        novalidate
        data-testid="search-form"
      >
        <button
          type="button"
          class="filters-toggle"
          aria-controls="search-filters"
          [attr.aria-expanded]="filtersOpen()"
          (click)="toggleFilters()"
          data-testid="search-filters-toggle"
        >
          <app-icon name="filter" />
          <span>Filtros</span>
          <span class="filters-count" data-testid="search-filters-count">{{ filtersLabel() }}</span>
        </button>

        <div id="search-filters" class="filters" [class.filters-open]="filtersOpen()">
          <div class="filters-grid">
            <div class="field">
              <label for="search-q">Nombre del equipo</label>
              <input
                id="search-q"
                type="search"
                formControlName="q"
                maxlength="120"
                data-testid="search-q"
                [attr.aria-invalid]="errorFor('q') ? 'true' : null"
                [attr.aria-describedby]="errorFor('q') ? 'search-q-error' : null"
              />
              @if (errorFor('q'); as message) {
                <p
                  id="search-q-error"
                  class="field-error"
                  role="alert"
                  data-testid="search-q-error"
                >
                  <app-icon name="alert-circle" size="sm" />{{ message }}
                </p>
              }
            </div>

            <div class="field">
              <label for="search-category">Categoría</label>
              <select
                id="search-category"
                formControlName="categoryId"
                data-testid="search-category"
                [attr.aria-invalid]="errorFor('categoryId') ? 'true' : null"
                [attr.aria-describedby]="errorFor('categoryId') ? 'search-category-error' : null"
              >
                <option value="">Todas las categorías</option>
                @for (category of categories(); track category.id) {
                  <option [value]="category.id">{{ category.name }}</option>
                }
              </select>
              @if (errorFor('categoryId'); as message) {
                <p
                  id="search-category-error"
                  class="field-error"
                  role="alert"
                  data-testid="search-category-error"
                >
                  <app-icon name="alert-circle" size="sm" />{{ message }}
                </p>
              }
            </div>

            <div class="field">
              <label for="search-from">Fecha de inicio</label>
              <input
                id="search-from"
                type="date"
                formControlName="from"
                data-testid="search-from"
                [attr.aria-invalid]="errorFor('from') ? 'true' : null"
                [attr.aria-describedby]="errorFor('from') ? 'search-from-error' : null"
              />
              @if (errorFor('from'); as message) {
                <p
                  id="search-from-error"
                  class="field-error"
                  role="alert"
                  data-testid="search-from-error"
                >
                  <app-icon name="alert-circle" size="sm" />{{ message }}
                </p>
              }
            </div>

            <div class="field">
              <label for="search-to">Fecha de fin</label>
              <input
                id="search-to"
                type="date"
                formControlName="to"
                data-testid="search-to"
                [attr.aria-invalid]="errorFor('to') ? 'true' : null"
                [attr.aria-describedby]="errorFor('to') ? 'search-to-error' : null"
              />
              @if (errorFor('to'); as message) {
                <p
                  id="search-to-error"
                  class="field-error"
                  role="alert"
                  data-testid="search-to-error"
                >
                  <app-icon name="alert-circle" size="sm" />{{ message }}
                </p>
              }
            </div>
          </div>

          @if (categoriesError()) {
            <app-alert tone="error" role="alert" data-testid="search-categories-error">
              No se pudieron cargar las categorías.
              <button
                type="button"
                (click)="loadCategories()"
                data-testid="search-categories-retry"
              >
                Reintentar
              </button>
            </app-alert>
          }

          <button type="submit" [disabled]="loading()" data-testid="search-submit">
            <app-icon name="search" size="sm" />
            Buscar
          </button>
        </div>
      </form>

      @if (loading()) {
        <app-screen-state kind="loading" role="status" data-testid="search-loading">
          Buscando equipos...
        </app-screen-state>
      } @else if (error(); as message) {
        <app-screen-state kind="error" role="alert" data-testid="search-error">
          <p>{{ message }}</p>
          <button type="button" (click)="reload()" data-testid="search-retry">Reintentar</button>
        </app-screen-state>
      } @else if (page(); as current) {
        @if (current.content.length === 0) {
          <app-screen-state kind="empty" data-testid="search-empty">
            No se encontraron equipos con esos criterios.
          </app-screen-state>
        } @else {
          <table
            class="table table-stack search-table"
            aria-label="Resultados de la búsqueda"
            data-testid="search-results"
          >
            <thead>
              <tr>
                <th scope="col">Equipo</th>
                <th scope="col">Categoría</th>
                <th scope="col">Disponibilidad</th>
                <th scope="col">Acción</th>
              </tr>
            </thead>
            <tbody>
              @for (item of current.content; track item.id) {
                <tr [attr.data-testid]="'equipment-card-' + item.id">
                  <th scope="row" class="cell-name" data-label="Equipo">
                    <span class="equipment-name" data-testid="equipment-name">{{ item.name }}</span>
                    @if (item.description) {
                      <span class="equipment-description" data-testid="equipment-description">{{
                        item.description
                      }}</span>
                    }
                  </th>
                  <td data-label="Categoría" data-testid="equipment-category">
                    {{ item.categoryName }}
                  </td>
                  <td data-label="Disponibilidad">
                    <div class="availability">
                      <app-equipment-state-badge
                        [state]="stateOf(item)"
                        [attr.data-testid]="'equipment-availability-' + item.id"
                        [attr.data-state]="stateOf(item)"
                      >
                        {{ availabilityLabel(item) }}
                      </app-equipment-state-badge>
                      @if (stateOf(item) === 'available') {
                        <app-units-indicator [units]="item.availableUnits" />
                      }
                    </div>
                  </td>
                  <td class="cell-actions" data-label="Acción">
                    @if (canRequest(item)) {
                      <a
                        class="btn btn-primary request-link"
                        [routerLink]="['/loans/new']"
                        [queryParams]="requestParams(item)"
                        [attr.aria-label]="'Solicitar ' + item.name"
                        [attr.data-testid]="'equipment-request-' + item.id"
                      >
                        Solicitar
                      </a>
                    }
                  </td>
                </tr>
              }
            </tbody>
          </table>
          <app-pager
            [page]="current.page"
            [totalPages]="current.totalPages"
            label="Paginación de resultados"
            testIdPrefix="search"
            (pageChange)="goTo($event)"
          />
        }
      }
    </section>
  `,
})
export class CatalogSearchComponent implements OnInit {
  private readonly api = inject(EquipmentApiService);
  private readonly auth = inject(AuthService);
  private readonly fb = inject(FormBuilder).nonNullable;
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly injector = inject(Injector);

  readonly form = this.fb.group({
    q: [''],
    categoryId: [''],
    from: [todayInInstitution()],
    to: [todayInInstitution()],
  });

  private readonly formValue = toSignal(this.form.valueChanges, {
    initialValue: this.form.getRawValue(),
  });

  /** Filtros con valor: nombre no vacío y categoría distinta de "Todas las categorías". */
  readonly filtersCount = computed(() => {
    const value = this.formValue();
    return (value.q?.trim() ? 1 : 0) + (value.categoryId ? 1 : 0);
  });
  readonly filtersLabel = computed(() => {
    const count = this.filtersCount();
    if (count === 0) {
      return 'Sin filtros';
    }
    return count === 1 ? '1 filtro aplicado' : `${count} filtros aplicados`;
  });
  /** Presentación: el panel de filtros solo se pliega por debajo de 768 px (CSS). */
  readonly filtersOpen = signal(false);

  readonly categories = signal<CategoryResponse[]>([]);
  readonly categoriesError = signal(false);
  readonly page = signal<PageResponse<EquipmentAvailabilityResponse> | null>(null);
  readonly loading = signal(false);
  readonly error = signal<string | null>(null);
  readonly clientErrors = signal<FieldErrors>({});
  readonly serverErrors = signal<FieldErrors>({});

  /** Filtros con los que se obtuvo la página visible (el "Solicitar" usa este rango). */
  private applied: EquipmentSearchFilters | null = null;
  private pageIndex = 0;

  ngOnInit(): void {
    this.loadCategories();
    this.form.valueChanges.subscribe(() => {
      if (Object.keys(this.clientErrors()).length > 0) {
        this.clientErrors.set(this.rangeErrors());
      }
      this.serverErrors.set({});
    });
    this.submit();
  }

  errorFor(field: RangeField): string | null {
    return this.clientErrors()[field] ?? this.serverErrors()[field] ?? null;
  }

  loadCategories(): void {
    this.categoriesError.set(false);
    this.api.resetCategoriesCache();
    this.api.listCategories().subscribe({
      next: (list) => this.categories.set(list),
      error: () => this.categoriesError.set(true),
    });
  }

  toggleFilters(): void {
    this.filtersOpen.update((open) => !open);
  }

  submit(): void {
    const errors = this.rangeErrors();
    this.clientErrors.set(errors);
    if (Object.keys(errors).length > 0) {
      this.filtersOpen.set(true);
      focusFirstInvalid(this.host.nativeElement, this.injector);
      return;
    }
    this.filtersOpen.set(false);
    const value = this.form.getRawValue();
    this.applied = {
      q: value.q,
      categoryId: value.categoryId === '' ? null : Number(value.categoryId),
      from: value.from,
      to: value.to,
    };
    this.pageIndex = 0;
    this.load();
  }

  reload(): void {
    if (this.applied) {
      this.load();
    } else {
      this.submit();
    }
  }

  goTo(index: number): void {
    this.pageIndex = Math.max(0, index);
    this.load();
  }

  stateOf(item: EquipmentAvailabilityResponse): 'unavailable' | 'soldout' | 'available' {
    if (item.status === 'MANTENIMIENTO' || item.totalUnits === 0) {
      return 'unavailable';
    }
    return item.availableUnits <= 0 ? 'soldout' : 'available';
  }

  availabilityLabel(item: EquipmentAvailabilityResponse): string {
    switch (this.stateOf(item)) {
      case 'unavailable':
        return 'No disponible';
      case 'soldout':
        return 'Agotado en estas fechas';
      default:
        return item.availableUnits === 1
          ? '1 unidad disponible'
          : `${item.availableUnits} unidades disponibles`;
    }
  }

  /** Solo el ESTUDIANTE solicita, y solo equipos prestables con unidades libres. */
  canRequest(item: EquipmentAvailabilityResponse): boolean {
    return this.auth.role() === 'ESTUDIANTE' && this.stateOf(item) === 'available';
  }

  requestParams(item: EquipmentAvailabilityResponse): Record<string, string | number> {
    return {
      equipmentId: item.id,
      from: this.applied?.from ?? this.form.getRawValue().from,
      to: this.applied?.to ?? this.form.getRawValue().to,
    };
  }

  private rangeErrors(): FieldErrors {
    const { from, to } = this.form.getRawValue();
    return validateRange(from, to, todayInInstitution());
  }

  private load(): void {
    if (!this.applied) {
      return;
    }
    this.loading.set(true);
    this.error.set(null);
    this.serverErrors.set({});
    this.api.search(this.applied, this.pageIndex, PAGE_SIZE).subscribe({
      next: (result) => {
        this.page.set(result);
        this.loading.set(false);
      },
      error: (err: unknown) => {
        this.loading.set(false);
        this.handleError(err);
      },
    });
  }

  private handleError(err: unknown): void {
    if (!(err instanceof ApiError)) {
      this.error.set('No se pudo consultar el catálogo');
      return;
    }
    const mapped: FieldErrors = {};
    for (const fieldError of err.fieldErrors) {
      const field = fieldError.field as RangeField;
      if (['q', 'categoryId', 'from', 'to'].includes(field)) {
        mapped[field] ??= fieldError.message;
      }
    }
    if (Object.keys(mapped).length > 0) {
      this.page.set(null);
      this.serverErrors.set(mapped);
      this.filtersOpen.set(true);
      focusFirstInvalid(this.host.nativeElement, this.injector);
      return;
    }
    this.error.set(err.message);
  }
}
