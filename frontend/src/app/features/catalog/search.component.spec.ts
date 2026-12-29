import { Mock, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { of, throwError } from 'rxjs';

import { AuthService } from '../../core/auth/auth.service';
import { ApiError } from '../../core/errors/api-error';
import { Role } from '../../shared/models/role';
import { EquipmentApiService } from './equipment-api.service';
import { EquipmentAvailabilityResponse } from './models/equipment.models';
import { CatalogSearchComponent, validateRange } from './search.component';

const item = (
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
  availableUnits: 2,
  totalUnits: 5,
  ...over,
});

const pageOf = (content: EquipmentAvailabilityResponse[], page = 0, totalPages = 1) => ({
  content,
  page,
  size: 12,
  totalElements: content.length,
  totalPages,
});

describe('validateRange', () => {
  const today = '2026-11-15';
  it('acepta un rango válido de 7 días', () => {
    expect(validateRange('2026-11-15', '2026-11-21', today)).toEqual({});
  });
  it('rechaza 8 días en el campo fin', () => {
    expect(validateRange('2026-11-10', '2026-11-17', '2026-11-10')).toEqual({
      to: 'El rango máximo es de 7 días',
    });
  });
  it('rechaza fin anterior al inicio en el campo fin', () => {
    expect(validateRange('2026-11-16', '2026-11-15', today)).toEqual({
      to: 'La fecha fin no puede ser anterior a la fecha inicio',
    });
  });
  it('rechaza inicio pasado en el campo inicio', () => {
    expect(validateRange('2026-11-14', '2026-11-15', today)).toEqual({
      from: 'La fecha de inicio no puede ser anterior a hoy',
    });
  });
  it('exige ambas fechas', () => {
    expect(validateRange('', '', today)).toEqual({
      from: 'Ingresa la fecha de inicio',
      to: 'Ingresa la fecha de fin',
    });
  });
});

describe('CatalogSearchComponent', () => {
  let fixture: ComponentFixture<CatalogSearchComponent>;
  let search: Mock;
  let role: Role | null;

  const el = <T extends HTMLElement>(id: string): T | null =>
    fixture.nativeElement.querySelector(`[data-testid="${id}"]`);
  const text = (id: string): string | null => el(id)?.textContent?.trim() ?? null;
  const click = (id: string): void => {
    el(id)?.click();
    fixture.detectChanges();
  };
  const type = (id: string, value: string): void => {
    const input = el<HTMLInputElement>(id);
    if (input) {
      input.value = value;
      input.dispatchEvent(new Event(input.tagName === 'SELECT' ? 'change' : 'input'));
    }
    fixture.detectChanges();
  };
  const setup = (): void => {
    fixture = TestBed.createComponent(CatalogSearchComponent);
    fixture.detectChanges();
  };

  beforeEach(() => {
    vi.useFakeTimers({ toFake: ['Date'] });
    vi.setSystemTime(new Date('2026-11-15T15:00:00Z'));
    role = 'ESTUDIANTE';
    search = vi.fn().mockReturnValue(of(pageOf([item(1)])));
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        { provide: AuthService, useValue: { role: () => role } },
        {
          provide: EquipmentApiService,
          useValue: {
            search,
            listCategories: () => of([{ id: 1, name: 'Cómputo' }]),
            resetCategoriesCache: vi.fn(),
          },
        },
      ],
    });
  });

  afterEach(() => vi.useRealTimers());

  it('busca al abrir con el rango de hoy en Bogotá', () => {
    setup();
    expect(search).toHaveBeenCalledWith(
      { q: '', categoryId: null, from: '2026-11-15', to: '2026-11-15' },
      0,
      12,
    );
    expect(text('equipment-name')).toBe('Equipo 1');
    expect(text('equipment-availability-1')).toBe('2 unidades disponibles');
  });

  it('presenta los resultados en una tabla semántica con data-label por celda', () => {
    setup();
    const table = el('search-results');
    expect(table?.tagName).toBe('TABLE');
    expect(table?.getAttribute('aria-label')).toBe('Resultados de la búsqueda');
    expect(table?.classList.contains('table-stack')).toBe(true);
    const headers = Array.from(table?.querySelectorAll('thead th') ?? []).map((th) => [
      th.textContent?.trim(),
      th.getAttribute('scope'),
    ]);
    expect(headers).toEqual([
      ['Equipo', 'col'],
      ['Categoría', 'col'],
      ['Disponibilidad', 'col'],
      ['Acción', 'col'],
    ]);
    const row = el('equipment-card-1');
    expect(row?.tagName).toBe('TR');
    expect(row?.querySelector('th')?.getAttribute('scope')).toBe('row');
    const labels = Array.from(row?.querySelectorAll('[data-label]') ?? []).map((cell) =>
      cell.getAttribute('data-label'),
    );
    expect(labels).toEqual(['Equipo', 'Categoría', 'Disponibilidad', 'Acción']);
  });

  it('muestra los estados agotado y no disponible', () => {
    search.mockReturnValue(
      of(
        pageOf([
          item(1, { availableUnits: 0 }),
          item(2, { status: 'MANTENIMIENTO', availableUnits: 3 }),
          item(3, { availableUnits: 1 }),
          item(4, { availableUnits: 0, totalUnits: 0 }),
        ]),
      ),
    );
    setup();
    expect(text('equipment-availability-4')).toBe('No disponible');
    expect(el('equipment-request-4')).toBeNull();
    expect(text('equipment-availability-1')).toBe('Agotado en estas fechas');
    expect(text('equipment-availability-2')).toBe('No disponible');
    expect(text('equipment-availability-3')).toBe('1 unidad disponible');
    expect(el('equipment-request-1')).toBeNull();
    expect(el('equipment-request-2')).toBeNull();
    expect(el('equipment-request-3')).not.toBeNull();
  });

  it('el estudiante ve Solicitar con equipo y rango; los demás roles no', () => {
    setup();
    const link = el<HTMLAnchorElement>('equipment-request-1');
    expect(link?.getAttribute('href')).toBe(
      '/loans/new?equipmentId=1&from=2026-11-15&to=2026-11-15',
    );

    role = 'ENCARGADO';
    setup();
    expect(el('equipment-request-1')).toBeNull();
  });

  it('no ejecuta la búsqueda con rango inválido y muestra el error en su campo', () => {
    setup();
    search.mockClear();
    type('search-to', '2026-11-23');
    click('search-submit');
    expect(search).not.toHaveBeenCalled();
    expect(text('search-to-error')).toBe('El rango máximo es de 7 días');

    type('search-from', '2026-11-14');
    type('search-to', '2026-11-15');
    click('search-submit');
    expect(text('search-from-error')).toBe('La fecha de inicio no puede ser anterior a hoy');
    expect(el('search-to-error')).toBeNull();
  });

  it('envía categoría y texto en la búsqueda', () => {
    setup();
    type('search-q', 'cámara');
    type('search-category', '1');
    click('search-submit');
    expect(search).toHaveBeenLastCalledWith(
      { q: 'cámara', categoryId: 1, from: '2026-11-15', to: '2026-11-15' },
      0,
      12,
    );
  });

  it('muestra el estado vacío', () => {
    search.mockReturnValue(of(pageOf([])));
    setup();
    expect(text('search-empty')).toContain('No se encontraron equipos');
  });

  it('muestra el error y permite reintentar', () => {
    search.mockReturnValueOnce(
      throwError(() => new ApiError('Error del servidor', 500, 'INTERNAL')),
    );
    setup();
    expect(text('search-error')).toContain('Error del servidor');
    click('search-retry');
    expect(el('search-results')).not.toBeNull();
  });

  it('pinta los errores por campo devueltos por el servidor', () => {
    search.mockReturnValueOnce(
      throwError(
        () =>
          new ApiError('La solicitud tiene datos inválidos', 400, 'VALIDATION_ERROR', null, [
            { field: 'to', message: 'El rango máximo es de 7 días' },
          ]),
      ),
    );
    setup();
    expect(text('search-to-error')).toBe('El rango máximo es de 7 días');
    expect(el('search-error')).toBeNull();
  });

  it('pagina con anterior y siguiente', () => {
    search.mockReturnValue(of(pageOf([item(1)], 0, 2)));
    setup();
    expect(el<HTMLButtonElement>('search-prev')?.disabled).toBe(true);
    click('search-next');
    expect(search).toHaveBeenLastCalledWith(expect.anything(), 1, 12);
  });
  it('muestra el indicador de unidades solo en equipos con unidades libres', () => {
    search.mockReturnValue(
      of(
        pageOf([
          item(1, { availableUnits: 8 }),
          item(2, { availableUnits: 0 }),
          item(3, { status: 'MANTENIMIENTO' }),
        ]),
      ),
    );
    setup();
    const dots = (id: number): number =>
      el(`equipment-card-${id}`)?.querySelectorAll('app-units-indicator .dot').length ?? -1;
    expect(dots(1)).toBe(5);
    expect(el('equipment-card-1')?.querySelector('app-units-indicator .more')).not.toBeNull();
    expect(dots(2)).toBe(0);
    expect(dots(3)).toBe(0);
    expect(text('equipment-availability-1')).toBe('8 unidades disponibles');
  });

  describe('panel de filtros', () => {
    it('cuenta nombre no vacío y categoría distinta de "Todas"; las fechas no cuentan', () => {
      setup();
      expect(text('search-filters-count')).toBe('Sin filtros');
      type('search-q', '  ');
      expect(text('search-filters-count')).toBe('Sin filtros');
      type('search-q', 'cámara');
      expect(text('search-filters-count')).toBe('1 filtro aplicado');
      type('search-category', '1');
      expect(text('search-filters-count')).toBe('2 filtros aplicados');
      type('search-from', '2026-11-16');
      type('search-q', '');
      expect(text('search-filters-count')).toBe('1 filtro aplicado');
    });

    it('se abre y cierra con el botón y se cierra tras buscar sin errores', () => {
      setup();
      const toggle = el('search-filters-toggle');
      expect(toggle?.getAttribute('aria-expanded')).toBe('false');
      expect(toggle?.getAttribute('aria-controls')).toBe('search-filters');
      click('search-filters-toggle');
      expect(toggle?.getAttribute('aria-expanded')).toBe('true');
      expect(fixture.nativeElement.querySelector('#search-filters.filters-open')).not.toBeNull();
      click('search-submit');
      expect(toggle?.getAttribute('aria-expanded')).toBe('false');
    });

    it('permanece abierto si el rango es inválido', () => {
      setup();
      click('search-filters-toggle');
      type('search-to', '2026-11-23');
      click('search-submit');
      expect(el('search-filters-toggle')?.getAttribute('aria-expanded')).toBe('true');
      expect(el('search-to')?.getAttribute('aria-invalid')).toBe('true');
    });
  });
});
