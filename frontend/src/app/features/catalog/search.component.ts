import { ChangeDetectionStrategy, Component, OnInit, inject, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule } from '@angular/forms';
import { RouterLink } from '@angular/router';

import { AuthService } from '../../core/auth/auth.service';
import { ApiError } from '../../core/errors/api-error';
import { PageResponse } from '../../shared/models/page-response';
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
  imports: [ReactiveFormsModule, RouterLink],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <section data-testid="page-search" aria-labelledby="search-title">
      <h2 id="search-title">Catálogo de equipos</h2>

      <form [formGroup]="form" (ngSubmit)="submit()" novalidate data-testid="search-form">
        <div>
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
            <p id="search-q-error" role="alert" data-testid="search-q-error">{{ message }}</p>
          }
        </div>

        <div>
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
            <p id="search-category-error" role="alert" data-testid="search-category-error">
              {{ message }}
            </p>
          }
          @if (categoriesError()) {
            <p role="alert" data-testid="search-categories-error">
              No se pudieron cargar las categorías.
              <button
                type="button"
                (click)="loadCategories()"
                data-testid="search-categories-retry"
              >
                Reintentar
              </button>
            </p>
          }
        </div>

        <div>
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
            <p id="search-from-error" role="alert" data-testid="search-from-error">{{ message }}</p>
          }
        </div>

        <div>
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
            <p id="search-to-error" role="alert" data-testid="search-to-error">{{ message }}</p>
          }
        </div>

        <button type="submit" [disabled]="loading()" data-testid="search-submit">Buscar</button>
      </form>

      @if (loading()) {
        <p role="status" data-testid="search-loading">Buscando equipos...</p>
      } @else if (error(); as message) {
        <div role="alert" data-testid="search-error">
          <p>{{ message }}</p>
          <button type="button" (click)="reload()" data-testid="search-retry">Reintentar</button>
        </div>
      } @else if (page(); as current) {
        @if (current.content.length === 0) {
          <p data-testid="search-empty">No se encontraron equipos con esos criterios.</p>
        } @else {
          <ul aria-label="Resultados de la búsqueda" data-testid="search-results">
            @for (item of current.content; track item.id) {
              <li [attr.data-testid]="'equipment-card-' + item.id">
                <h3 data-testid="equipment-name">{{ item.name }}</h3>
                <p data-testid="equipment-category">{{ item.categoryName }}</p>
                @if (item.description) {
                  <p data-testid="equipment-description">{{ item.description }}</p>
                }
                <p
                  [attr.data-testid]="'equipment-availability-' + item.id"
                  [attr.data-state]="stateOf(item)"
                >
                  {{ availabilityLabel(item) }}
                </p>
                @if (canRequest(item)) {
                  <a
                    [routerLink]="['/loans/new']"
                    [queryParams]="requestParams(item)"
                    [attr.aria-label]="'Solicitar ' + item.name"
                    [attr.data-testid]="'equipment-request-' + item.id"
                  >
                    Solicitar
                  </a>
                }
              </li>
            }
          </ul>
          <nav aria-label="Paginación de resultados" data-testid="search-pager">
            <button
              type="button"
              (click)="goTo(current.page - 1)"
              [disabled]="current.page <= 0"
              data-testid="search-prev"
            >
              Anterior
            </button>
            <span data-testid="search-page-info">
              Página {{ current.page + 1 }} de {{ current.totalPages }}
            </span>
            <button
              type="button"
              (click)="goTo(current.page + 1)"
              [disabled]="current.page + 1 >= current.totalPages"
              data-testid="search-next"
            >
              Siguiente
            </button>
          </nav>
        }
      }
    </section>
  `,
})
export class CatalogSearchComponent implements OnInit {
  private readonly api = inject(EquipmentApiService);
  private readonly auth = inject(AuthService);
  private readonly fb = inject(FormBuilder).nonNullable;

  readonly form = this.fb.group({
    q: [''],
    categoryId: [''],
    from: [todayInInstitution()],
    to: [todayInInstitution()],
  });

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

  submit(): void {
    const errors = this.rangeErrors();
    this.clientErrors.set(errors);
    if (Object.keys(errors).length > 0) {
      return;
    }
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
    if (item.status === 'MANTENIMIENTO') {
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
      return;
    }
    this.error.set(err.message);
  }
}
