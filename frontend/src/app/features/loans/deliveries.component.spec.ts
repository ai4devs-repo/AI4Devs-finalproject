import { Mock, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { of, throwError } from 'rxjs';

import { ApiError } from '../../core/errors/api-error';
import { DeliveriesComponent } from './deliveries.component';
import { LoanApiService } from './loan-api.service';
import { LoanResponse, LoanSummaryResponse } from './models/loan.models';

const summary = (id: number): LoanSummaryResponse => ({
  id,
  status: 'APROBADO',
  startDate: '2026-11-10',
  endDate: '2026-11-12',
  requester: 'Ana',
  items: [{ equipmentId: 1, name: 'Trípode', quantity: 2 }],
  pickupDeadline: '2026-11-10T10:00:00-05:00',
  closureNote: null,
  createdAt: '2026-11-01T10:00:00-05:00',
});

const detail = (id: number, status: LoanResponse['status'] = 'APROBADO'): LoanResponse => ({
  id,
  status,
  startDate: '2026-11-10',
  endDate: '2026-11-12',
  effectiveEndDate: status === 'ENTREGADO' ? '2026-11-12' : null,
  requester: 'Ana',
  items: [],
  pickupDeadline: '2026-11-10T10:00:00-05:00',
  deliveredAt: status === 'ENTREGADO' ? '2026-11-10T09:00:00-05:00' : null,
  closureNote: null,
  createdAt: '2026-11-01T10:00:00-05:00',
});

const pageOf = (content: LoanSummaryResponse[]) => ({
  content,
  page: 0,
  size: 20,
  totalElements: content.length,
  totalPages: 1,
});

describe('DeliveriesComponent', () => {
  let fixture: ComponentFixture<DeliveriesComponent>;
  let listInbox: Mock;
  let deliver: Mock;

  const el = <T extends HTMLElement>(id: string): T | null =>
    fixture.nativeElement.querySelector(`[data-testid="${id}"]`);
  const text = (id: string): string => el(id)?.textContent?.replace(/\s+/g, ' ').trim() ?? '';
  const click = (id: string): void => {
    el(id)?.click();
    fixture.detectChanges();
  };
  const setup = (): void => {
    TestBed.configureTestingModule({
      providers: [{ provide: LoanApiService, useValue: { listInbox, deliver } }],
    });
    fixture = TestBed.createComponent(DeliveriesComponent);
    fixture.detectChanges();
  };

  beforeEach(() => {
    listInbox = vi.fn().mockReturnValue(of(pageOf([summary(1)])));
    deliver = vi.fn();
  });

  it('lista los préstamos APROBADOS en una tabla semántica con el plazo de recogida', () => {
    setup();
    expect(listInbox).toHaveBeenCalledWith(
      { status: 'APROBADO', from: null, to: null, sort: 'startDate' },
      0,
      20,
    );
    const root: HTMLElement = fixture.nativeElement;
    const headers = Array.from(root.querySelectorAll('thead th[scope="col"]')).map((h) =>
      h.textContent?.trim(),
    );
    expect(headers).toEqual([
      'Solicitante',
      'Fechas',
      'Equipos',
      'Plazo de recogida',
      'Estado',
      'Acciones',
    ]);
    expect(root.querySelector('table.table-stack')?.getAttribute('aria-label')).toBeTruthy();
    expect(text('delivery-requester-1')).toBe('Ana');
    expect(text('delivery-pickup-1')).toContain('10:00');
    expect(text('delivery-pickup-1')).not.toBe('No disponible');
  });

  it('toma el plazo de recogida del resumen y no consulta el detalle por fila', () => {
    const getById = vi.fn();
    listInbox.mockReturnValue(of(pageOf([summary(1), { ...summary(2), pickupDeadline: null }])));
    TestBed.configureTestingModule({
      providers: [{ provide: LoanApiService, useValue: { listInbox, getById, deliver } }],
    });
    fixture = TestBed.createComponent(DeliveriesComponent);
    fixture.detectChanges();
    expect(getById).not.toHaveBeenCalled();
    expect(text('delivery-pickup-1')).toContain('10:00');
    expect(text('delivery-pickup-2')).toBe('No disponible');
  });

  it('muestra el estado vacío', () => {
    listInbox.mockReturnValue(of(pageOf([])));
    setup();
    expect(el('delivery-empty')).not.toBeNull();
  });

  it('muestra el error de carga y permite reintentar', () => {
    listInbox.mockReturnValueOnce(throwError(() => new ApiError('Fallo', 500, 'INTERNAL')));
    setup();
    expect(text('delivery-list-error')).toContain('Fallo');
    click('delivery-retry');
    expect(listInbox).toHaveBeenCalledTimes(2);
    expect(el('delivery-row-1')).not.toBeNull();
  });

  it('pide confirmación, entrega y muestra la fecha fin efectiva', () => {
    deliver.mockReturnValue(of(detail(1, 'ENTREGADO')));
    setup();
    click('delivery-deliver-1');
    expect(el('delivery-prompt-1')).not.toBeNull();
    expect(deliver).not.toHaveBeenCalled();
    click('delivery-confirm-1');
    expect(deliver).toHaveBeenCalledWith(1);
    expect(el('delivery-done-1')).not.toBeNull();
    expect(text('delivery-effective-end-1')).toContain('12/11/2026');
    expect(el('delivery-status-1')?.getAttribute('data-status')).toBe('ENTREGADO');
  });

  it('cancelar la confirmación no entrega', () => {
    setup();
    click('delivery-deliver-1');
    click('delivery-cancel-1');
    expect(deliver).not.toHaveBeenCalled();
    expect(el('delivery-deliver-1')).not.toBeNull();
  });

  it('traduce el 409 y detalla las unidades insuficientes', () => {
    deliver.mockReturnValue(
      throwError(
        () =>
          new ApiError(
            'Unidades',
            409,
            'INSUFFICIENT_UNITS',
            null,
            [],
            [{ equipmentId: 1, name: 'Trípode', requested: 2, available: 0 }],
          ),
      ),
    );
    setup();
    click('delivery-deliver-1');
    click('delivery-confirm-1');
    expect(text('delivery-error-1')).toContain('Unidades insuficientes');
    expect(text('delivery-shortages-1')).toContain('Trípode: pide 2 y hay 0 disponibles');
    expect(el('delivery-done-1')).toBeNull();
  });

  it('ofrece actualizar la lista cuando el préstamo ya no está aprobado', () => {
    deliver.mockReturnValue(throwError(() => new ApiError('x', 409, 'LOAN_NOT_APPROVED')));
    setup();
    click('delivery-deliver-1');
    click('delivery-confirm-1');
    expect(text('delivery-error-1')).toContain('Solo se entregan préstamos aprobados');
    click('delivery-refresh-1');
    expect(listInbox).toHaveBeenCalledTimes(2);
  });
});
