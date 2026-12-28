import { Mock, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { of, throwError } from 'rxjs';

import { ApiError } from '../../core/errors/api-error';
import { EquipmentApiService } from './equipment-api.service';
import { EquipmentFormComponent } from './equipment-form.component';
import { EquipmentResponse } from './models/equipment.models';

const existing: EquipmentResponse = {
  id: 9,
  inventoryCode: 'LAB-009',
  name: 'Proyector',
  description: null,
  categoryId: 2,
  categoryName: 'Audiovisual',
  totalUnits: 4,
  committedUnits: 0,
  status: 'DISPONIBLE',
  version: 6,
  createdAt: '2026-11-01T10:00:00',
};

describe('EquipmentFormComponent', () => {
  let fixture: ComponentFixture<EquipmentFormComponent>;
  let create: Mock;
  let update: Mock;

  const el = <T extends HTMLElement>(id: string): T =>
    fixture.nativeElement.querySelector(`[data-testid="${id}"]`);
  const text = (id: string): string | null => el(id)?.textContent?.trim() ?? null;
  const fill = (id: string, value: string): void => {
    const input = el<HTMLInputElement>(id);
    input.value = value;
    input.dispatchEvent(new Event('input'));
    input.dispatchEvent(new Event('change'));
    input.dispatchEvent(new Event('blur'));
  };
  const submit = (): void => {
    el('equipment-submit').click();
    fixture.detectChanges();
  };
  const fillValid = (): void => {
    fill('equipment-inventoryCode', 'LAB-001');
    fill('equipment-name', 'Portátil Lenovo');
    const select = el<HTMLSelectElement>('equipment-categoryId');
    select.selectedIndex = 1;
    select.dispatchEvent(new Event('change'));
    fill('equipment-totalUnits', '5');
    fixture.detectChanges();
  };

  const setup = (equipment: EquipmentResponse | null = null): void => {
    fixture = TestBed.createComponent(EquipmentFormComponent);
    fixture.componentRef.setInput('equipment', equipment);
    fixture.componentRef.setInput('categories', [
      { id: 1, name: 'Cómputo' },
      { id: 2, name: 'Audiovisual' },
    ]);
    fixture.detectChanges();
  };

  beforeEach(() => {
    create = vi.fn();
    update = vi.fn();
    TestBed.configureTestingModule({
      providers: [{ provide: EquipmentApiService, useValue: { create, update } }],
    });
  });

  it('muestra los obligatorios y no llama al backend', () => {
    setup();
    fill('equipment-totalUnits', '');
    submit();
    expect(text('equipment-inventoryCode-error')).toBe('Ingresa el código de inventario');
    expect(text('equipment-name-error')).toBe('Ingresa el nombre del equipo');
    expect(text('equipment-categoryId-error')).toBe('Selecciona una categoría');
    expect(text('equipment-totalUnits-error')).toBe('Ingresa las unidades');
    expect(create).not.toHaveBeenCalled();
  });

  it('rechaza unidades menores a 1', () => {
    setup();
    fillValid();
    fill('equipment-totalUnits', '0');
    submit();
    expect(text('equipment-totalUnits-error')).toBe('Las unidades deben ser al menos 1');
    expect(create).not.toHaveBeenCalled();
  });

  it('crea un equipo y emite saved', () => {
    create.mockReturnValue(of(existing));
    setup();
    const saved = vi.fn();
    fixture.componentInstance.saved.subscribe(saved);
    fillValid();
    submit();
    expect(create).toHaveBeenCalledWith({
      inventoryCode: 'LAB-001',
      name: 'Portátil Lenovo',
      description: null,
      categoryId: 1,
      totalUnits: 5,
      status: 'DISPONIBLE',
    });
    expect(saved).toHaveBeenCalledWith(existing);
  });

  it('precarga y envía la versión al editar', () => {
    update.mockReturnValue(of(existing));
    setup(existing);
    expect(text('equipment-form-title')).toBe('Editar equipo');
    expect(el<HTMLInputElement>('equipment-name').value).toBe('Proyector');
    submit();
    expect(update).toHaveBeenCalledWith(
      9,
      expect.objectContaining({ version: 6, categoryId: 2, totalUnits: 4 }),
    );
  });

  it('marca el código duplicado en su campo', () => {
    create.mockReturnValue(
      throwError(
        () => new ApiError('El código de inventario ya existe', 409, 'INVENTORY_CODE_EXISTS'),
      ),
    );
    setup();
    fillValid();
    submit();
    expect(text('equipment-inventoryCode-error')).toBe('El código de inventario ya existe');
  });

  it('muestra los errores por campo del backend', () => {
    create.mockReturnValue(
      throwError(
        () =>
          new ApiError('Datos inválidos', 400, 'VALIDATION_ERROR', null, [
            { field: 'totalUnits', message: 'Las unidades deben ser al menos 1' },
          ]),
      ),
    );
    setup();
    fillValid();
    submit();
    expect(text('equipment-totalUnits-error')).toBe('Las unidades deben ser al menos 1');
  });

  it('muestra las unidades comprometidas en el campo de unidades', () => {
    update.mockReturnValue(
      throwError(() => new ApiError('Hay 3 unidades comprometidas', 409, 'COMMITTED_UNITS')),
    );
    setup(existing);
    submit();
    expect(text('equipment-totalUnits-error')).toBe('Hay 3 unidades comprometidas');
  });

  it('emite conflict ante CONCURRENT_MODIFICATION', () => {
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
    setup(existing);
    const conflict = vi.fn();
    fixture.componentInstance.conflict.subscribe(conflict);
    submit();
    expect(conflict).toHaveBeenCalledWith(
      'Otra operación modificó este registro. Actualiza e intenta de nuevo',
    );
  });

  it('muestra el error general para fallos inesperados', () => {
    create.mockReturnValue(throwError(() => new ApiError('Error interno', 500, 'INTERNAL_ERROR')));
    setup();
    fillValid();
    submit();
    expect(text('equipment-form-error')).toBe('Error interno');
  });

  it('CA5: envía MANTENIMIENTO cuando se elige "No disponible" y ofrece solo los dos estados', () => {
    update.mockReturnValue(of({ ...existing, status: 'MANTENIMIENTO', version: 7 }));
    setup(existing);
    const select = el<HTMLSelectElement>('equipment-status');
    expect(Array.from(select.options).map((o) => o.text)).toEqual(['Disponible', 'No disponible']);
    select.value = 'MANTENIMIENTO';
    select.dispatchEvent(new Event('change'));
    fixture.detectChanges();
    submit();
    expect(update).toHaveBeenCalledWith(
      9,
      expect.objectContaining({ status: 'MANTENIMIENTO', version: 6 }),
    );
  });

  it('RN-02a.1: recorta espacios del código y del nombre y envía la descripción escrita', () => {
    create.mockReturnValue(of(existing));
    setup();
    fillValid();
    fill('equipment-inventoryCode', '  LAB-001  ');
    fill('equipment-name', '  Portátil Lenovo ');
    fill('equipment-description', ' 14 pulgadas ');
    submit();
    expect(create).toHaveBeenCalledWith(
      expect.objectContaining({
        inventoryCode: 'LAB-001',
        name: 'Portátil Lenovo',
        description: '14 pulgadas',
      }),
    );
  });

  it('HU-UI-09: al enviar con errores enfoca el primer campo inválido y lo enlaza a su mensaje', async () => {
    setup();
    document.body.appendChild(fixture.nativeElement);
    submit();
    await fixture.whenStable();
    const first = el<HTMLInputElement>('equipment-inventoryCode');
    expect(first.getAttribute('aria-invalid')).toBe('true');
    expect(first.getAttribute('aria-describedby')).toBe('equipment-inventoryCode-error');
    expect(el('equipment-inventoryCode-error').getAttribute('role')).toBe('alert');
    expect(document.activeElement).toBe(first);
    fixture.nativeElement.remove();
  });
});
