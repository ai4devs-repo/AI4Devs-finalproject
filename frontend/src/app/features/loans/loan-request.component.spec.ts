import { Mock, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ActivatedRoute, Router, provideRouter } from '@angular/router';
import { of, throwError } from 'rxjs';

import { ApiError } from '../../core/errors/api-error';
import { EquipmentApiService } from '../catalog/equipment-api.service';
import { EquipmentAvailabilityResponse } from '../catalog/models/equipment.models';
import { LoanApiService } from './loan-api.service';
import { LoanRequestComponent } from './loan-request.component';

const equipment = (
  id: number,
  over: Partial<EquipmentAvailabilityResponse> = {},
): EquipmentAvailabilityResponse => ({
  id,
  inventoryCode: `LAB-00${id}`,
  name: `Equipo ${id}`,
  description: null,
  categoryId: 1,
  categoryName: 'Cómputo',
  status: 'DISPONIBLE',
  availableUnits: 3,
  totalUnits: 5,
  ...over,
});

const pageOf = (content: EquipmentAvailabilityResponse[]) => ({
  content,
  page: 0,
  size: 100,
  totalElements: content.length,
  totalPages: 1,
});

describe('LoanRequestComponent', () => {
  let fixture: ComponentFixture<LoanRequestComponent>;
  let search: Mock;
  let create: Mock;
  let getEligibility: Mock;
  let navigate: Mock;
  let params: Record<string, string>;

  const el = <T extends HTMLElement>(id: string): T | null =>
    fixture.nativeElement.querySelector(`[data-testid="${id}"]`);
  const text = (id: string): string | null => el(id)?.textContent?.trim() ?? null;
  const type = (id: string, value: string): void => {
    const input = el<HTMLInputElement>(id);
    if (input) {
      input.value = value;
      input.dispatchEvent(new Event('input'));
    }
    fixture.detectChanges();
  };
  const submit = (): void => {
    el('loan-submit')?.click();
    fixture.detectChanges();
  };
  const setup = (): void => {
    fixture = TestBed.createComponent(LoanRequestComponent);
    fixture.detectChanges();
  };
  const apiError = (status: number, code: string, message: string, extra: Partial<ApiError> = {}) =>
    new ApiError(message, status, code, null, extra.fieldErrors ?? [], extra.items ?? []);

  beforeEach(() => {
    vi.useFakeTimers({ toFake: ['Date'] });
    vi.setSystemTime(new Date('2026-11-15T15:00:00Z'));
    params = { equipmentId: '1', from: '2026-11-16', to: '2026-11-18' };
    search = vi.fn().mockReturnValue(of(pageOf([equipment(1), equipment(2)])));
    create = vi.fn().mockReturnValue(of({ id: 154 }));
    getEligibility = vi.fn().mockReturnValue(of({ inProgressCount: 0, limit: 3 }));
    navigate = vi.fn().mockResolvedValue(true);
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        { provide: EquipmentApiService, useValue: { search } },
        { provide: LoanApiService, useValue: { create, getEligibility } },
        {
          provide: ActivatedRoute,
          useValue: { snapshot: { queryParamMap: { get: (k: string) => params[k] ?? null } } },
        },
      ],
    });
    vi.spyOn(TestBed.inject(Router), 'navigate').mockImplementation(navigate);
  });

  afterEach(() => vi.useRealTimers());

  it('precarga el equipo y las fechas desde la URL', () => {
    setup();
    expect(el<HTMLInputElement>('loan-start')?.value).toBe('2026-11-16');
    expect(el<HTMLInputElement>('loan-end')?.value).toBe('2026-11-18');
    expect(search).toHaveBeenCalledWith(
      { q: '', categoryId: null, from: '2026-11-16', to: '2026-11-18' },
      0,
      50,
    );
    expect(text('cart-item-name-1')).toBe('Equipo 1');
    expect(el<HTMLInputElement>('cart-qty-1')?.value).toBe('1');
  });

  it('encuentra el equipo precargado en una página posterior del catálogo', () => {
    search
      .mockReturnValueOnce(of({ ...pageOf([equipment(2)]), totalPages: 2 }))
      .mockReturnValueOnce(of({ ...pageOf([equipment(1)]), page: 1, totalPages: 2 }));
    setup();
    expect(search).toHaveBeenCalledTimes(2);
    expect(search.mock.calls[1][1]).toBe(1);
    expect(text('cart-item-name-1')).toBe('Equipo 1');
    expect(el('loan-cart-preload-error')).toBeNull();
  });

  it('avisa si el equipo precargado ya no está disponible', () => {
    search.mockReturnValue(of(pageOf([equipment(1, { availableUnits: 0 })])));
    setup();
    expect(el('cart-item-1')).toBeNull();
    expect(text('loan-cart-preload-error')).toContain('no está disponible');
  });

  it('envía la solicitud y navega a mis solicitudes', () => {
    setup();
    type('cart-qty-1', '2');
    submit();
    expect(create).toHaveBeenCalledWith({
      startDate: '2026-11-16',
      endDate: '2026-11-18',
      items: [{ equipmentId: 1, quantity: 2 }],
    });
    expect(navigate).toHaveBeenCalledWith(['/loans/mine'], { queryParams: { created: 154 } });
  });

  it('valida el rango en el cliente sin enviar', () => {
    setup();
    type('loan-end', '2026-11-25');
    submit();
    expect(text('loan-end-error')).toBe('El rango máximo es de 7 días');
    type('loan-end', '2026-11-10');
    submit();
    expect(text('loan-end-error')).toBe('La fecha fin no puede ser anterior a la fecha inicio');
    type('loan-start', '2026-11-14');
    type('loan-end', '2026-11-14');
    submit();
    expect(text('loan-start-error')).toBe('La fecha de inicio no puede ser anterior a hoy');
    expect(create).not.toHaveBeenCalled();
  });

  it('rechaza cantidad 0 y carrito vacío', () => {
    setup();
    type('cart-qty-1', '0');
    submit();
    expect(text('cart-error-1')).toBe('La cantidad debe ser al menos 1');
    el('cart-remove-1')?.click();
    fixture.detectChanges();
    expect(el('loan-cart-empty')).not.toBeNull();
    submit();
    expect(text('loan-cart-error')).toBe('Agrega al menos un equipo a la solicitud');
    expect(create).not.toHaveBeenCalled();
  });

  it('muestra el detalle por ítem de un 409 de unidades insuficientes', () => {
    search.mockReturnValue(of(pageOf([equipment(1), equipment(2)])));
    setup();
    el('add-button-2');
    type('loan-add-q', 'Equipo');
    el('loan-add-search')?.click();
    fixture.detectChanges();
    el('add-button-2')?.click();
    fixture.detectChanges();
    create.mockReturnValue(
      throwError(() =>
        apiError(409, 'INSUFFICIENT_UNITS', 'Unidades insuficientes', {
          items: [{ equipmentId: 2, name: 'Equipo 2', requested: 1, available: 0 }],
        }),
      ),
    );
    submit();
    expect(text('cart-error-2')).toBe('Unidades insuficientes. Pediste 1. Disponibles: 0.');
    expect(el('cart-error-1')).toBeNull();
    expect(el('loan-request-error')?.getAttribute('data-code')).toBe('INSUFFICIENT_UNITS');
    expect(navigate).not.toHaveBeenCalled();
  });

  it('muestra el límite de 3 y el préstamo vencido', () => {
    setup();
    create.mockReturnValue(
      throwError(() => apiError(409, 'LOAN_LIMIT_REACHED', 'Ya tienes 3 préstamos en curso')),
    );
    submit();
    expect(text('loan-request-error')).toContain('Ya tienes 3 préstamos en curso');
    expect(el('loan-request-view-mine')).not.toBeNull();

    create.mockReturnValue(
      throwError(() =>
        apiError(409, 'OVERDUE_LOAN_PENDING', 'Tienes un préstamo vencido pendiente de devolución'),
      ),
    );
    submit();
    expect(text('loan-request-error')).toContain('Tienes un préstamo vencido pendiente');
  });

  it('muestra equipo no disponible', () => {
    setup();
    create.mockReturnValue(
      throwError(() => apiError(409, 'EQUIPMENT_UNAVAILABLE', 'Equipo no disponible')),
    );
    submit();
    expect(text('loan-request-error')).toContain('Equipo no disponible');
  });

  it('asigna los errores 400 al campo y al ítem correspondiente', () => {
    setup();
    create.mockReturnValue(
      throwError(() =>
        apiError(400, 'VALIDATION_ERROR', 'Datos inválidos', {
          fieldErrors: [
            { field: 'endDate', message: 'El rango máximo es de 7 días' },
            { field: 'items[0].quantity', message: 'La cantidad debe ser al menos 1' },
          ],
        }),
      ),
    );
    submit();
    expect(text('loan-end-error')).toBe('El rango máximo es de 7 días');
    expect(text('cart-error-1')).toBe('La cantidad debe ser al menos 1');
    expect(el('loan-request-error')).toBeNull();
  });

  it('avisa al abrir si ya alcanzó el límite', () => {
    getEligibility.mockReturnValue(of({ inProgressCount: 3, limit: 3 }));
    setup();
    expect(text('loan-request-warning')).toBe('Ya tienes 3 préstamos en curso');
  });

  it('busca otros equipos con el rango y evita duplicados', () => {
    setup();
    type('loan-add-q', 'Equipo');
    el('loan-add-search')?.click();
    fixture.detectChanges();
    expect(search).toHaveBeenLastCalledWith(
      { q: 'Equipo', categoryId: null, from: '2026-11-16', to: '2026-11-18' },
      0,
      6,
    );
    expect(el<HTMLButtonElement>('add-button-1')?.disabled).toBe(true);
    expect(el<HTMLButtonElement>('add-button-2')?.disabled).toBe(false);
  });

  it('no busca con un rango inválido', () => {
    setup();
    type('loan-end', '2026-11-10');
    search.mockClear();
    el('loan-add-search')?.click();
    fixture.detectChanges();
    expect(search).not.toHaveBeenCalled();
    expect(text('loan-add-error')).toContain('rango de fechas válido');
  });

  it('muestra las condiciones de la solicitud', () => {
    setup();
    expect(text('loan-condition-range')).toBe('El rango máximo es de 7 días');
    expect(text('loan-condition-limit')).toBe('Máximo 3 préstamos en curso');
  });

  it('el aviso de elegibilidad conserva role="status" y no lleva enlace', () => {
    getEligibility.mockReturnValue(of({ inProgressCount: 0, limit: 3, hasOverdueLoan: true }));
    setup();
    const warning = el('loan-request-warning');
    expect(warning?.getAttribute('role')).toBe('status');
    expect(warning?.querySelector('a')).toBeNull();
    expect(warning?.textContent).toContain('Tienes un préstamo vencido pendiente de devolución');
  });

  it('marca el campo inválido, lo enlaza con su error y enfoca el primero al enviar', async () => {
    setup();
    type('loan-end', '2026-11-25');
    submit();
    await fixture.whenStable();
    const end = el<HTMLInputElement>('loan-end');
    expect(end?.getAttribute('aria-invalid')).toBe('true');
    expect(end?.getAttribute('aria-describedby')).toBe('loan-end-error');
    expect(document.activeElement).toBe(end);
  });

  it('con el carrito vacío enlaza el error con la búsqueda y la enfoca', async () => {
    params = {};
    setup();
    submit();
    await fixture.whenStable();
    const query = el<HTMLInputElement>('loan-add-q');
    expect(query?.getAttribute('aria-invalid')).toBe('true');
    expect(query?.getAttribute('aria-describedby')).toBe('loan-cart-error');
    expect(document.activeElement).toBe(query);
  });

  it('enlaza la cantidad inválida con su error', () => {
    setup();
    type('cart-qty-1', '0');
    submit();
    const qty = el<HTMLInputElement>('cart-qty-1');
    expect(qty?.getAttribute('aria-invalid')).toBe('true');
    expect(qty?.getAttribute('aria-describedby')).toBe('cart-error-1');
  });

  it('el error general con límite alcanzado conserva role="alert" y el enlace a mis solicitudes', () => {
    setup();
    create.mockReturnValue(
      throwError(() => apiError(409, 'LOAN_LIMIT_REACHED', 'Ya tienes 3 préstamos en curso')),
    );
    submit();
    expect(el('loan-request-error')?.getAttribute('role')).toBe('alert');
    expect(el('loan-request-error')?.getAttribute('data-code')).toBe('LOAN_LIMIT_REACHED');
    expect(el('loan-request-view-mine')?.textContent?.trim()).toBe('Ver mis solicitudes');
  });
});
