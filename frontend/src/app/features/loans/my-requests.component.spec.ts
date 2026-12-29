import { Mock, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ActivatedRoute, provideRouter } from '@angular/router';
import { of, throwError } from 'rxjs';

import { ApiError } from '../../core/errors/api-error';
import { LoanApiService } from './loan-api.service';
import { LoanSummaryResponse } from './models/loan.models';
import { MyRequestsComponent } from './my-requests.component';

const loan = (id: number, over: Partial<LoanSummaryResponse> = {}): LoanSummaryResponse => ({
  id,
  status: 'SOLICITADO',
  startDate: '2026-11-10',
  endDate: '2026-11-12',
  requester: 'Ana',
  items: [{ equipmentId: 1, name: 'Trípode', quantity: 2 }],
  closureNote: null,
  createdAt: '2026-11-01T10:00:00-05:00',
  ...over,
});

const pageOf = (content: LoanSummaryResponse[], page = 0, totalPages = 1) => ({
  content,
  page,
  size: 10,
  totalElements: content.length,
  totalPages,
});

describe('MyRequestsComponent', () => {
  let fixture: ComponentFixture<MyRequestsComponent>;
  let listMine: Mock;

  const el = <T extends HTMLElement>(id: string): T | null =>
    fixture.nativeElement.querySelector(`[data-testid="${id}"]`);
  const text = (id: string): string | null => el(id)?.textContent?.trim() ?? null;
  const setup = (created: string | null = null): void => {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        { provide: LoanApiService, useValue: { listMine } },
        {
          provide: ActivatedRoute,
          useValue: { snapshot: { queryParamMap: { get: () => created } } },
        },
      ],
    });
    fixture = TestBed.createComponent(MyRequestsComponent);
    fixture.detectChanges();
  };

  beforeEach(() => {
    listMine = vi.fn().mockReturnValue(of(pageOf([loan(5)])));
  });

  it('muestra la solicitud con estado, fechas e ítems', () => {
    setup();
    expect(listMine).toHaveBeenCalledWith({ status: null }, 0, 10);
    expect(text('loan-status-5')).toBe('Solicitado');
    expect(el('loan-status-5')?.getAttribute('data-status')).toBe('SOLICITADO');
    expect(text('loan-dates-5')).toBe('Del 10/11/2026 al 12/11/2026');
    expect(text('loan-item-5-1')).toBe('Trípode x 2');
    expect(el('loan-reason-5')).toBeNull();
  });

  it('muestra el motivo de un rechazo', () => {
    listMine.mockReturnValue(
      of(pageOf([loan(6, { status: 'RECHAZADO', closureNote: 'Equipo reservado para examen' })])),
    );
    setup();
    expect(text('loan-reason-6')).toBe('Motivo: Equipo reservado para examen');
  });

  it('muestra el estado vacío', () => {
    listMine.mockReturnValue(of(pageOf([])));
    setup();
    expect(text('my-requests-empty')).toContain('Aún no tienes solicitudes');
  });

  it('muestra el error y reintenta', () => {
    listMine.mockReturnValueOnce(throwError(() => new ApiError('Fallo', 500, 'X')));
    setup();
    expect(text('my-requests-error')).toContain('Fallo');
    el('my-requests-retry')?.click();
    fixture.detectChanges();
    expect(listMine).toHaveBeenCalledTimes(2);
    expect(el('my-requests-list')).not.toBeNull();
  });

  it('filtra por estado y vuelve a la primera página', () => {
    setup();
    const select = el<HTMLSelectElement>('my-requests-status');
    if (select) {
      select.value = 'VENCIDO';
      select.dispatchEvent(new Event('change'));
    }
    fixture.detectChanges();
    expect(listMine).toHaveBeenLastCalledWith({ status: 'VENCIDO' }, 0, 10);
  });

  it('pagina con anterior y siguiente', () => {
    listMine.mockReturnValue(of(pageOf([loan(1)], 0, 2)));
    setup();
    expect(el<HTMLButtonElement>('my-requests-prev')?.disabled).toBe(true);
    el('my-requests-next')?.click();
    expect(listMine).toHaveBeenLastCalledWith({ status: null }, 1, 10);
  });

  it('confirma la solicitud recién creada', () => {
    setup('154');
    expect(text('my-requests-created')).toContain('Solicitud #154 creada');
  });

  it('destaca la fecha fin solo en ENTREGADO y VENCIDO', () => {
    listMine.mockReturnValue(
      of(
        pageOf([
          loan(1, { status: 'ENTREGADO', endDate: '2026-03-12' }),
          loan(2, { status: 'VENCIDO', endDate: '2026-03-07' }),
          loan(3, { status: 'APROBADO' }),
          loan(4, { status: 'SOLICITADO' }),
        ]),
      ),
    );
    setup();
    expect(text('loan-end-date-1')).toContain('Fecha fin:');
    expect(text('loan-end-date-1')).toContain('12/03/2026');
    expect(text('loan-end-date-2')).toContain('07/03/2026');
    expect(el('loan-end-date-3')).toBeNull();
    expect(el('loan-end-date-4')).toBeNull();
  });

  it('pinta la etiqueta de estado con su estado en el atributo', () => {
    listMine.mockReturnValue(of(pageOf([loan(7, { status: 'VENCIDO' })])));
    setup();
    expect(text('loan-status-7')).toBe('Vencido');
    expect(el('loan-status-7')?.getAttribute('data-status')).toBe('VENCIDO');
  });

  it('muestra el motivo en CANCELADO y el paginador con sus textos', () => {
    listMine.mockReturnValue(
      of(pageOf([loan(8, { status: 'CANCELADO', closureNote: 'Cancelado por usuario' })], 1, 3)),
    );
    setup();
    expect(text('loan-reason-8')).toBe('Motivo: Cancelado por usuario');
    expect(text('my-requests-page-info')).toBe('Página 2 de 3');
  });

  it('conserva "Nueva solicitud" con la lista vacía y con filtro', () => {
    listMine.mockReturnValue(of(pageOf([])));
    setup();
    expect(el('my-requests-new')).not.toBeNull();
    const select = el<HTMLSelectElement>('my-requests-status');
    if (select) {
      select.value = 'DEVUELTO';
      select.dispatchEvent(new Event('change'));
    }
    fixture.detectChanges();
    expect(text('my-requests-empty')).toBe('No tienes solicitudes con ese estado.');
  });

  it('presenta una tabla semántica con encabezados, primera celda de fila y data-label', () => {
    listMine.mockReturnValue(
      of(pageOf([loan(9, { status: 'RECHAZADO', closureNote: 'No recogido' }), loan(10)])),
    );
    setup();
    const table = el('my-requests-list');
    expect(table?.tagName).toBe('TABLE');
    expect(table?.getAttribute('aria-label')).toBe('Mis solicitudes');
    expect(table?.classList.contains('table-stack')).toBe(true);
    const headers = Array.from(table?.querySelectorAll('thead th') ?? []);
    expect(headers.map((h) => h.textContent?.trim())).toEqual([
      'Estado',
      'Fechas',
      'Equipos',
      'Motivo',
    ]);
    expect(headers.every((h) => h.getAttribute('scope') === 'col')).toBe(true);
    const row = el('loan-card-9');
    expect(row?.tagName).toBe('TR');
    const rowHeader = row?.querySelector('th[scope="row"]');
    expect(rowHeader?.textContent).toContain('Solicitud #9');
    expect(
      Array.from(row?.querySelectorAll('td') ?? []).map((c) => c.getAttribute('data-label')),
    ).toEqual(['Fechas', 'Equipos', 'Motivo']);
    expect(text('loan-reason-9')).toBe('Motivo: No recogido');
    expect(el('loan-card-10')?.querySelector('td.cell-reason')?.textContent?.trim()).toBe('');
  });
});
