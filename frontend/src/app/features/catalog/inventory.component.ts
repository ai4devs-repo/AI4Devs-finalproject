import { ChangeDetectionStrategy, Component, OnInit, inject, signal } from '@angular/core';

import { ApiError } from '../../core/errors/api-error';
import { AlertComponent } from '../../shared/ui/alert/alert.component';
import { EQUIPMENT_STATUS_TO_STATE, EquipmentState } from '../../shared/ui/badge/badge-presets';
import { EquipmentStateBadgeComponent } from '../../shared/ui/badge/equipment-state-badge.component';
import { IconComponent } from '../../shared/ui/icon/icon.component';
import { PagerComponent } from '../../shared/ui/pager/pager.component';
import { ScreenStateComponent } from '../../shared/ui/screen-state/screen-state.component';
import { PageResponse } from '../../shared/models/page-response';
import { fallbackPageIndex } from '../../shared/utils/pagination';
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
  imports: [
    AlertComponent,
    EquipmentFormComponent,
    EquipmentStateBadgeComponent,
    IconComponent,
    PagerComponent,
    ScreenStateComponent,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './inventory.component.scss',
  template: `
    <section class="stack" data-testid="page-inventory">
      <div class="page-header">
        <h1>Inventario</h1>
        <button
          type="button"
          class="btn-primary"
          (click)="openCreate()"
          data-testid="inventory-new"
        >
          <app-icon name="plus" size="sm" />
          Nuevo equipo
        </button>
      </div>

      @if (notice(); as message) {
        <app-alert [tone]="noticeTone()" role="status" data-testid="inventory-notice">{{
          message
        }}</app-alert>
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
          <app-alert tone="error" role="alert" data-testid="inventory-categories-error">
            No se pudieron cargar las categorías.
            <button
              type="button"
              (click)="loadCategories()"
              data-testid="inventory-categories-retry"
            >
              Reintentar
            </button>
          </app-alert>
        }
      }

      @if (loading()) {
        <app-screen-state kind="loading" role="status" data-testid="inventory-loading"
          >Cargando inventario...</app-screen-state
        >
      } @else if (error(); as message) {
        <app-screen-state kind="error" role="alert" data-testid="inventory-error">
          <p>{{ message }}</p>
          <button type="button" (click)="load()" data-testid="inventory-retry">Reintentar</button>
        </app-screen-state>
      } @else if (page(); as current) {
        @if (current.content.length === 0) {
          <app-screen-state kind="empty" data-testid="inventory-empty"
            >Aún no hay equipos registrados.</app-screen-state
          >
        } @else {
          <table class="table table-stack inventory-table" data-testid="inventory-table">
            <caption class="visually-hidden">
              Equipos del catálogo
            </caption>
            <thead>
              <tr>
                <th scope="col">Nombre</th>
                <th scope="col">Código</th>
                <th scope="col">Categoría</th>
                <th scope="col" class="num">Unidades</th>
                <th scope="col">Estado</th>
                <th scope="col">Acciones</th>
              </tr>
            </thead>
            <tbody>
              @for (item of current.content; track item.id) {
                <tr [attr.data-testid]="'inventory-row-' + item.id">
                  <td class="cell-name" data-label="Nombre" data-testid="inventory-name">
                    {{ item.name }}
                  </td>
                  <td data-label="Código" data-testid="inventory-code">{{ item.inventoryCode }}</td>
                  <td data-label="Categoría" data-testid="inventory-category">
                    {{ item.categoryName }}
                  </td>
                  <td class="num" data-label="Unidades" data-testid="inventory-units">
                    {{ item.totalUnits }}
                  </td>
                  <td data-label="Estado" data-testid="inventory-status">
                    <app-equipment-state-badge [state]="stateOf(item)">{{
                      statusLabel(item)
                    }}</app-equipment-state-badge>
                  </td>
                  <td class="cell-actions">
                    <button
                      type="button"
                      (click)="openEdit(item)"
                      [attr.aria-label]="'Editar ' + item.name"
                      [attr.data-testid]="'inventory-edit-' + item.id"
                    >
                      <app-icon name="pencil" size="sm" />
                      Editar
                    </button>
                    @if (confirmingId() === item.id) {
                      <div
                        class="retire-confirm"
                        role="group"
                        [attr.aria-label]="'Confirmar la baja de ' + item.name"
                      >
                        <p class="retire-warning">
                          Se dará de baja «{{ item.name }}» y se rechazarán sus solicitudes
                          pendientes. Esta acción no se puede deshacer.
                        </p>
                        @if (retireError(); as message) {
                          <app-alert
                            tone="error"
                            role="alert"
                            [attr.data-testid]="'inventory-retire-error-' + item.id"
                            >{{ message }}</app-alert
                          >
                        }
                        <button
                          type="button"
                          class="btn-danger"
                          [disabled]="retiring()"
                          (click)="confirmRetire(item)"
                          [attr.data-testid]="'inventory-retire-confirm-' + item.id"
                        >
                          {{ retiring() ? 'Dando de baja...' : 'Confirmar baja' }}
                        </button>
                        <button
                          type="button"
                          [disabled]="retiring()"
                          (click)="cancelRetire()"
                          [attr.data-testid]="'inventory-retire-cancel-' + item.id"
                        >
                          Cancelar
                        </button>
                      </div>
                    } @else {
                      <button
                        type="button"
                        (click)="askRetire(item)"
                        [attr.aria-label]="'Dar de baja ' + item.name"
                        [attr.data-testid]="'inventory-retire-' + item.id"
                      >
                        Dar de baja
                      </button>
                    }
                  </td>
                </tr>
              }
            </tbody>
          </table>
          <app-pager
            [page]="current.page"
            [totalPages]="current.totalPages"
            label="Paginación del inventario"
            testIdPrefix="inventory"
            (pageChange)="goTo($event)"
          />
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
  readonly noticeTone = signal<'success' | 'warning'>('success');
  readonly formKey = signal(0);
  readonly confirmingId = signal<number | null>(null);
  readonly retiring = signal(false);
  readonly retireError = signal<string | null>(null);

  private pageIndex = 0;

  ngOnInit(): void {
    this.loadCategories();
    this.load();
  }

  statusLabel(item: EquipmentResponse): string {
    return item.totalUnits === 0
      ? EQUIPMENT_STATUS_LABELS.MANTENIMIENTO
      : EQUIPMENT_STATUS_LABELS[item.status];
  }

  stateOf(item: EquipmentResponse): EquipmentState {
    return item.totalUnits === 0
      ? EQUIPMENT_STATUS_TO_STATE.MANTENIMIENTO
      : EQUIPMENT_STATUS_TO_STATE[item.status];
  }

  askRetire(item: EquipmentResponse): void {
    this.notice.set(null);
    this.retireError.set(null);
    this.confirmingId.set(item.id);
  }

  cancelRetire(): void {
    this.confirmingId.set(null);
    this.retireError.set(null);
  }

  confirmRetire(item: EquipmentResponse): void {
    if (this.retiring()) return;
    this.retiring.set(true);
    this.retireError.set(null);
    this.api.retire(item.id).subscribe({
      next: (result) => {
        this.retiring.set(false);
        this.confirmingId.set(null);
        const count = result.rejectedLoanIds.length;
        this.noticeTone.set('success');
        this.notice.set(
          count === 0
            ? `Equipo «${item.name}» dado de baja`
            : `Equipo «${item.name}» dado de baja. ${count === 1 ? 'Se rechazó 1 solicitud pendiente' : `Se rechazaron ${count} solicitudes pendientes`}`,
        );
        this.load();
      },
      error: (err: unknown) => {
        this.retiring.set(false);
        if (err instanceof ApiError && err.code === 'EQUIPMENT_NOT_FOUND') {
          this.confirmingId.set(null);
          this.noticeTone.set('warning');
          this.notice.set('El equipo ya no existe o ya está dado de baja');
          this.load();
          return;
        }
        this.retireError.set(
          err instanceof ApiError
            ? err.code === 'EQUIPMENT_HAS_ACTIVE_LOANS'
              ? 'El equipo tiene préstamos activos'
              : err.message
            : 'No se pudo dar de baja el equipo',
        );
      },
    });
  }

  load(): void {
    this.loading.set(true);
    this.error.set(null);
    this.api.listInventory(this.pageIndex, PAGE_SIZE).subscribe({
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
    this.noticeTone.set('success');
    this.notice.set(wasEditing ? 'Equipo actualizado' : 'Equipo creado');
    this.load();
  }

  onConflict(message: string): void {
    this.closeForm();
    this.noticeTone.set('warning');
    this.notice.set(message);
    this.load();
  }
}
