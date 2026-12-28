import { ChangeDetectionStrategy, Component, OnInit, inject, signal } from '@angular/core';

import { ApiError } from '../../core/errors/api-error';
import { PageResponse } from '../../shared/models/page-response';
import { EquipmentApiService } from './equipment-api.service';
import { EquipmentFormComponent } from './equipment-form.component';
import {
  CategoryResponse,
  EQUIPMENT_STATUS_LABELS,
  EquipmentResponse,
} from './models/equipment.models';

const PAGE_SIZE = 20;

@Component({
  selector: 'app-inventory',
  imports: [EquipmentFormComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <section data-testid="page-inventory">
      <h2>Inventario</h2>

      <button type="button" (click)="openCreate()" data-testid="inventory-new">Nuevo equipo</button>

      @if (notice(); as message) {
        <p role="status" data-testid="inventory-notice">{{ message }}</p>
      }

      @if (formOpen()) {
        @for (key of [formKey()]; track key) {
          <app-equipment-form
            [equipment]="editing()"
            [categories]="categories()"
            (saved)="onSaved()"
            (cancelled)="closeForm()"
            (conflict)="onConflict($event)"
          />
        }
        @if (categoriesError()) {
          <p role="alert" data-testid="inventory-categories-error">
            No se pudieron cargar las categorías.
            <button
              type="button"
              (click)="loadCategories()"
              data-testid="inventory-categories-retry"
            >
              Reintentar
            </button>
          </p>
        }
      }

      @if (loading()) {
        <p role="status" data-testid="inventory-loading">Cargando inventario...</p>
      } @else if (error(); as message) {
        <div role="alert" data-testid="inventory-error">
          <p>{{ message }}</p>
          <button type="button" (click)="load()" data-testid="inventory-retry">Reintentar</button>
        </div>
      } @else if (page(); as current) {
        @if (current.content.length === 0) {
          <p data-testid="inventory-empty">Aún no hay equipos registrados.</p>
        } @else {
          <table data-testid="inventory-table">
            <caption>
              Equipos del catálogo
            </caption>
            <thead>
              <tr>
                <th scope="col">Nombre</th>
                <th scope="col">Código</th>
                <th scope="col">Categoría</th>
                <th scope="col">Unidades</th>
                <th scope="col">Estado</th>
                <th scope="col">Acciones</th>
              </tr>
            </thead>
            <tbody>
              @for (item of current.content; track item.id) {
                <tr [attr.data-testid]="'inventory-row-' + item.id">
                  <td data-testid="inventory-name">{{ item.name }}</td>
                  <td data-testid="inventory-code">{{ item.inventoryCode }}</td>
                  <td data-testid="inventory-category">{{ item.categoryName }}</td>
                  <td data-testid="inventory-units">{{ item.totalUnits }}</td>
                  <td data-testid="inventory-status">{{ statusLabel(item) }}</td>
                  <td>
                    <button
                      type="button"
                      (click)="openEdit(item)"
                      [attr.aria-label]="'Editar ' + item.name"
                      [attr.data-testid]="'inventory-edit-' + item.id"
                    >
                      Editar
                    </button>
                  </td>
                </tr>
              }
            </tbody>
          </table>
          <nav aria-label="Paginación del inventario" data-testid="inventory-pager">
            <button
              type="button"
              (click)="goTo(current.page - 1)"
              [disabled]="current.page <= 0"
              data-testid="inventory-prev"
            >
              Anterior
            </button>
            <span data-testid="inventory-page-info">
              Página {{ current.page + 1 }} de {{ current.totalPages }}
            </span>
            <button
              type="button"
              (click)="goTo(current.page + 1)"
              [disabled]="current.page + 1 >= current.totalPages"
              data-testid="inventory-next"
            >
              Siguiente
            </button>
          </nav>
        }
      }
    </section>
  `,
})
export class InventoryComponent implements OnInit {
  private readonly api = inject(EquipmentApiService);

  readonly page = signal<PageResponse<EquipmentResponse> | null>(null);
  readonly loading = signal(true);
  readonly error = signal<string | null>(null);
  readonly categories = signal<CategoryResponse[]>([]);
  readonly categoriesError = signal(false);
  readonly formOpen = signal(false);
  readonly editing = signal<EquipmentResponse | null>(null);
  readonly notice = signal<string | null>(null);
  readonly formKey = signal(0);

  private pageIndex = 0;

  ngOnInit(): void {
    this.loadCategories();
    this.load();
  }

  statusLabel(item: EquipmentResponse): string {
    return EQUIPMENT_STATUS_LABELS[item.status];
  }

  load(): void {
    this.loading.set(true);
    this.error.set(null);
    this.api.listInventory(this.pageIndex, PAGE_SIZE).subscribe({
      next: (result) => {
        this.page.set(result);
        this.loading.set(false);
      },
      error: (err: unknown) => {
        this.loading.set(false);
        this.error.set(err instanceof ApiError ? err.message : 'No se pudo cargar el inventario');
      },
    });
  }

  loadCategories(): void {
    this.categoriesError.set(false);
    this.api.resetCategoriesCache();
    this.api.listCategories().subscribe({
      next: (list) => this.categories.set(list),
      error: () => this.categoriesError.set(true),
    });
  }

  goTo(index: number): void {
    this.pageIndex = Math.max(0, index);
    this.load();
  }

  openCreate(): void {
    this.notice.set(null);
    this.editing.set(null);
    this.formKey.update((k) => k + 1);
    this.formOpen.set(true);
  }

  openEdit(item: EquipmentResponse): void {
    this.notice.set(null);
    this.editing.set(item);
    this.formKey.update((k) => k + 1);
    this.formOpen.set(true);
  }

  closeForm(): void {
    this.formOpen.set(false);
    this.editing.set(null);
  }

  onSaved(): void {
    const wasEditing = this.editing() !== null;
    this.closeForm();
    this.notice.set(wasEditing ? 'Equipo actualizado' : 'Equipo creado');
    this.load();
  }

  onConflict(message: string): void {
    this.closeForm();
    this.notice.set(message);
    this.load();
  }
}
