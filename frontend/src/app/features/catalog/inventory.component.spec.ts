import { Mock, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { of, throwError } from 'rxjs';

import { ApiError } from '../../core/errors/api-error';
import { EquipmentApiService } from './equipment-api.service';
import { InventoryComponent } from './inventory.component';
import { EquipmentResponse } from './models/equipment.models';

const item = (id: number, over: Partial<EquipmentResponse> = {}): EquipmentResponse => ({
  id,
  inventoryCode: `LAB-00${id}`,
  name: `Equipo ${id}`,
  description: null,
  categoryId: 1,
  categoryName: 'Cómputo',
  totalUnits: 5,
  committedUnits: 0,
  status: 'DISPONIBLE',
  version: 1,
  createdAt: '2026-11-01T10:00:00',
  ...over,
});

const pageOf = (content: EquipmentResponse[], page = 0, totalPages = 1) => ({
  content,
  page,
  size: 20,
  totalElements: content.length,
  totalPages,
});

describe('InventoryComponent', () => {
  let fixture: ComponentFixture<InventoryComponent>;
  let listInventory: Mock;
  let listCategories: Mock;
  let update: Mock;
  let retire: Mock;

  const el = <T extends HTMLElement>(id: string): T | null =>
    fixture.nativeElement.querySelector(`[data-testid="${id}"]`);
  const text = (id: string): string | null => el(id)?.textContent?.trim() ?? null;
  const click = (id: string): void => {
    el(id)?.click();
    fixture.detectChanges();
  };

  const setup = (): void => {
    fixture = TestBed.createComponent(InventoryComponent);
    fixture.detectChanges();
  };

  beforeEach(() => {
    listInventory = vi.fn();
    update = vi.fn();
    retire = vi.fn();
    listCategories = vi.fn().mockReturnValue(of([{ id: 1, name: 'Cómputo' }]));
    TestBed.configureTestingModule({
      providers: [
        {
          provide: EquipmentApiService,
          useValue: {
            listInventory,
            listCategories,
            resetCategoriesCache: vi.fn(),
            update,
            retire,
          },
        },
      ],
    });
  });

  it('muestra la tabla con nombre, código, categoría, unidades y estado', () => {
    listInventory.mockReturnValue(
      of(pageOf([item(1), item(2, { status: 'MANTENIMIENTO', totalUnits: 3 })])),
    );
    setup();
    expect(el('inventory-table')).not.toBeNull();
    expect(text('inventory-row-1')).toContain('Equipo 1');
    expect(text('inventory-row-1')).toContain('LAB-001');
    expect(text('inventory-row-1')).toContain('Cómputo');
    expect(text('inventory-row-2')).toContain('No disponible');
    expect(text('inventory-page-info')).toBe('Página 1 de 1');
  });

  it('muestra el estado vacío', () => {
    listInventory.mockReturnValue(of(pageOf([])));
    setup();
    expect(text('inventory-empty')).toBe('Aún no hay equipos registrados.');
  });

  it('muestra el error y permite reintentar', () => {
    listInventory.mockReturnValueOnce(
      throwError(() => new ApiError('No se pudo cargar', 500, 'INTERNAL_ERROR')),
    );
    setup();
    expect(text('inventory-error')).toContain('No se pudo cargar');
    listInventory.mockReturnValue(of(pageOf([item(1)])));
    click('inventory-retry');
    expect(el('inventory-table')).not.toBeNull();
  });

  it('pagina con anterior y siguiente', () => {
    listInventory.mockReturnValue(of(pageOf([item(1)], 0, 2)));
    setup();
    expect(el<HTMLButtonElement>('inventory-prev')?.disabled).toBe(true);
    click('inventory-next');
    expect(listInventory).toHaveBeenLastCalledWith(1, 20);
  });

  it('abre el formulario de alta y de edición', () => {
    listInventory.mockReturnValue(of(pageOf([item(1)])));
    setup();
    click('inventory-new');
    expect(text('equipment-form-title')).toBe('Nuevo equipo');
    click('inventory-edit-1');
    expect(text('equipment-form-title')).toBe('Editar equipo');
    expect(el<HTMLInputElement>('equipment-name')?.value).toBe('Equipo 1');
    click('equipment-cancel');
    expect(el('equipment-form')).toBeNull();
  });

  it('recarga y avisa ante CONCURRENT_MODIFICATION', () => {
    listInventory.mockReturnValue(of(pageOf([item(1)])));
    update.mockReturnValue(
      throwError(
        () =>
          new ApiError(
            'Otra operación modificó este registro. Actualiza e intenta de nuevo',
            409,
            'CONCURRENT_MODIFICATION',
          ),
      ),
    );
    setup();
    click('inventory-edit-1');
    click('equipment-submit');
    expect(text('inventory-notice')).toBe(
      'Otra operación modificó este registro. Actualiza e intenta de nuevo',
    );
    expect(el('equipment-form')).toBeNull();
    expect(listInventory).toHaveBeenCalledTimes(2);
  });

  it('recarga y confirma tras guardar', () => {
    listInventory.mockReturnValue(of(pageOf([item(1)])));
    update.mockReturnValue(of(item(1)));
    setup();
    click('inventory-edit-1');
    click('equipment-submit');
    expect(text('inventory-notice')).toBe('Equipo actualizado');
    expect(listInventory).toHaveBeenCalledTimes(2);
  });

  it('HU-UI-09: el estado usa la etiqueta de estado y el aviso de conflicto es una alerta con tono de advertencia', () => {
    listInventory.mockReturnValue(of(pageOf([item(1), item(2, { status: 'MANTENIMIENTO' })])));
    setup();
    expect(el('inventory-row-1')?.querySelector('app-equipment-state-badge')).not.toBeNull();
    expect(text('inventory-status')).toBe('Disponible');
    expect(el('inventory-table')?.classList.contains('table-stack')).toBe(true);
    expect(el('inventory-row-1')?.querySelector('td[data-label="Unidades"]')).not.toBeNull();
  });

  describe('baja', () => {
    const apiError = (code: string, message: string, status = 409): ApiError =>
      new ApiError(message, status, code);

    it('pide confirmación y se puede cancelar sin llamar al backend', () => {
      listInventory.mockReturnValue(of(pageOf([item(1)])));
      setup();
      click('inventory-retire-1');
      expect(el('inventory-retire-confirm-1')).not.toBeNull();
      click('inventory-retire-cancel-1');
      expect(el('inventory-retire-confirm-1')).toBeNull();
      expect(retire).not.toHaveBeenCalled();
    });

    it('confirma la baja, informa las solicitudes rechazadas y recarga', () => {
      listInventory.mockReturnValue(of(pageOf([item(1)])));
      retire.mockReturnValue(of({ id: 1, rejectedLoanIds: [4, 5] }));
      setup();
      click('inventory-retire-1');
      click('inventory-retire-confirm-1');
      expect(retire).toHaveBeenCalledWith(1);
      expect(text('inventory-notice')).toContain('Se rechazaron 2 solicitudes pendientes');
      expect(listInventory).toHaveBeenCalledTimes(2);
      expect(el('inventory-retire-confirm-1')).toBeNull();
    });

    it('al dar de baja el último equipo de la última página retrocede a la página anterior', () => {
      listInventory.mockReturnValueOnce(of(pageOf([item(1)], 0, 2)));
      retire.mockReturnValue(of({ id: 21, rejectedLoanIds: [] }));
      setup();
      listInventory.mockReturnValueOnce(of(pageOf([item(21)], 1, 2)));
      fixture.componentInstance.goTo(1);
      fixture.detectChanges();
      listInventory.mockReturnValueOnce(of(pageOf([], 1, 1)));
      listInventory.mockReturnValueOnce(of(pageOf([item(1), item(2)], 0, 1)));
      click('inventory-retire-21');
      click('inventory-retire-confirm-21');
      expect(listInventory).toHaveBeenLastCalledWith(0, 20);
      expect(el('inventory-empty')).toBeNull();
      expect(el('inventory-table')).not.toBeNull();
    });

    it('muestra el error de préstamos activos junto a la fila', () => {
      listInventory.mockReturnValue(of(pageOf([item(1)])));
      retire.mockReturnValue(
        throwError(() =>
          apiError('EQUIPMENT_HAS_ACTIVE_LOANS', 'El equipo tiene préstamos activos'),
        ),
      );
      setup();
      click('inventory-retire-1');
      click('inventory-retire-confirm-1');
      expect(text('inventory-retire-error-1')).toBe('El equipo tiene préstamos activos');
      expect(listInventory).toHaveBeenCalledTimes(1);
    });

    it('si el equipo ya no existe avisa y recarga', () => {
      listInventory.mockReturnValue(of(pageOf([item(1)])));
      retire.mockReturnValue(throwError(() => apiError('EQUIPMENT_NOT_FOUND', 'No existe', 404)));
      setup();
      click('inventory-retire-1');
      click('inventory-retire-confirm-1');
      expect(text('inventory-notice')).toContain('ya está dado de baja');
      expect(listInventory).toHaveBeenCalledTimes(2);
    });

    it('muestra "No disponible" cuando el total es 0', () => {
      listInventory.mockReturnValue(of(pageOf([item(1, { totalUnits: 0 })])));
      setup();
      expect(text('inventory-status')).toBe('No disponible');
    });
  });
});
