import { Mock, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { of, throwError } from 'rxjs';

import { ApiError } from '../../core/errors/api-error';
import { LoanApiService } from './loan-api.service';
import { LoanResponse, LoanReturnResponse, LoanSummaryResponse } from './models/loan.models';
import { ReturnsComponent } from './returns.component';

const summary = (id: number, over: Partial<LoanSummaryResponse> = {}): LoanSummaryResponse => ({
  id,
  status: 'ENTREGADO',
  startDate: '2026-11-10',
  endDate: '2026-11-12',
  requester: 'Ana',
  items: [
    { equipmentId: 1, name: 'Trípode', quantity: 3 },
    { equipmentId: 2, name: 'Cámara', quantity: 1 },
  ],
  closureNote: null,
  createdAt: '2026-11-01T10:00:00-05:00',
  ...over,
});

const returned = (id: number): LoanReturnResponse => ({
  loan: {
    id,
    status: 'DEVUELTO',
    startDate: '2026-11-10',
    endDate: '2026-11-12',
    effectiveEndDate: '2026-11-12',
    requester: 'Ana',
    items: [],
    pickupDeadline: null,
    returnedAt: '2026-11-12T10:00:00-05:00',
    closureNote: null,
    createdAt: '2026-11-01T10:00:00-05:00',
  } satisfies LoanResponse,
  affectedApprovedLoans: [],
});

const pageOf = (content: LoanSummaryResponse[]) => ({
  content,
  page: 0,
  size: 20,
  totalElements: content.length,
  totalPages: 1,
});

describe('ReturnsComponent', () => {
  let fixture: ComponentFixture<ReturnsComponent>;
  let listInbox: Mock;
  let returnLoan: Mock;

  const el = <T extends HTMLElement>(id: string): T | null =>
    fixture.nativeElement.querySelector(`[data-testid="${id}"]`);
  const text = (id: string): string => el(id)?.textContent?.replace(/\s+/g, ' ').trim() ?? '';
  const click = (id: string): void => {
    el(id)?.click();
    fixture.detectChanges();
  };
  const type = (id: string, value: string): void => {
    const input = el<HTMLInputElement>(id) as HTMLInputElement;
    input.value = value;
    input.dispatchEvent(new Event('input'));
    fixture.detectChanges();
  };
  const setup = (): void => {
    TestBed.configureTestingModule({
      providers: [{ provide: LoanApiService, useValue: { listInbox, returnLoan } }],
    });
    fixture = TestBed.createComponent(ReturnsComponent);
    fixture.detectChanges();
  };

  beforeEach(() => {
    listInbox = vi.fn().mockReturnValue(of(pageOf([summary(1)])));
    returnLoan = vi.fn();
  });

  it('lista los ENTREGADOS en una tabla semántica y usa la fecha fin efectiva si existe', () => {
    listInbox.mockReturnValue(of(pageOf([summary(1, { effectiveEndDate: '2026-11-15' })])));
    setup();
    expect(listInbox).toHaveBeenCalledWith(
      { status: 'ENTREGADO', from: null, to: null, sort: 'startDate' },
      0,
      20,
    );
    const headers = Array.from(fixture.nativeElement.querySelectorAll('thead th[scope="col"]')).map(
      (h) => (h as HTMLElement).textContent?.trim(),
    );
    expect(headers).toEqual(['Solicitante', 'Equipos', 'Fecha fin', 'Estado', 'Acciones']);
    expect(text('return-requester-1')).toBe('Ana');
    expect(text('return-end-date-1')).toContain('15');
  });

  it('cambia al filtro de vencidos y recarga', () => {
    setup();
    const select = el<HTMLSelectElement>('return-status-filter') as HTMLSelectElement;
    select.value = 'VENCIDO';
    select.dispatchEvent(new Event('change'));
    expect(listInbox).toHaveBeenLastCalledWith(
      { status: 'VENCIDO', from: null, to: null, sort: 'startDate' },
      0,
      20,
    );
  });

  it('muestra vacío y error con reintento', () => {
    listInbox.mockReturnValue(of(pageOf([])));
    setup();
    expect(el('return-empty')).not.toBeNull();
    listInbox.mockReturnValue(throwError(() => new ApiError('Sin conexión', 0, 'NETWORK')));
    click('return-reload');
    expect(text('return-list-error')).toContain('Sin conexión');
    listInbox.mockReturnValue(of(pageOf([summary(1)])));
    click('return-retry');
    expect(el('return-row-1')).not.toBeNull();
  });

  it('valida que la suma coincida y exige observación con desperfectos', () => {
    setup();
    click('return-start-1');
    type('return-good-1-1', '1');
    type('return-defective-1-1', '1');
    click('return-review-1');
    expect(text('return-sum-error-1-1')).toContain('deben sumar 3');
    expect(el('return-good-1-1')?.getAttribute('aria-invalid')).toBe('true');
    type('return-good-1-1', '2');
    click('return-review-1');
    expect(el('return-sum-error-1-1')).toBeNull();
    expect(text('return-notes-error-1-1')).toBe('La observación es obligatoria');
    expect(returnLoan).not.toHaveBeenCalled();
  });

  it('rechaza valores vacíos con mensaje en español', () => {
    setup();
    click('return-start-1');
    type('return-good-1-1', '');
    click('return-review-1');
    expect(text('return-good-error-1-1')).toBe('Indica un número entero de 0 o más');
  });

  it('confirma y envía las líneas por condición, y muestra el resultado', () => {
    returnLoan.mockReturnValue(of(returned(1)));
    setup();
    click('return-start-1');
    type('return-good-1-1', '2');
    type('return-defective-1-1', '1');
    type('return-notes-1-1', '  Lente rayado ');
    click('return-review-1');
    expect(el('return-prompt-1')).not.toBeNull();
    click('return-confirm-1');
    expect(returnLoan).toHaveBeenCalledWith(1, {
      items: [
        {
          equipmentId: 1,
          lines: [
            { condition: 'BUENO', quantity: 2 },
            { condition: 'CON_DESPERFECTOS', quantity: 1, notes: 'Lente rayado' },
          ],
        },
        { equipmentId: 2, lines: [{ condition: 'BUENO', quantity: 1 }] },
      ],
    });
    expect(el('return-done-1')).not.toBeNull();
    expect(el('return-returned-at-1')).not.toBeNull();
    expect(el('return-status-1')?.getAttribute('data-status')).toBe('DEVUELTO');
  });

  it('envía DANADO y PERDIDO con su observación, avisa del inventario y lista los afectados', () => {
    const response: LoanReturnResponse = {
      ...returned(1),
      affectedApprovedLoans: [
        summary(9, {
          status: 'APROBADO',
          requester: 'Luis',
          items: [{ equipmentId: 1, name: 'Trípode', quantity: 3 }],
        }),
      ],
    };
    returnLoan.mockReturnValue(of(response));
    setup();
    click('return-start-1');
    type('return-good-1-1', '0');
    type('return-damaged-1-1', '2');
    type('return-lost-1-1', '1');
    click('return-review-1');
    expect(text('return-notes-error-1-1')).toBe('');
    expect(text('return-notes-damaged-error-1-1')).toBe('La observación es obligatoria');
    expect(text('return-notes-lost-error-1-1')).toBe('La observación es obligatoria');
    expect(el('return-prompt-1')).toBeNull();
    type('return-notes-damaged-1-1', 'Golpe');
    type('return-notes-lost-1-1', 'Extraviado');
    click('return-review-1');
    expect(el('return-inventory-warning-1')).not.toBeNull();
    click('return-confirm-1');
    expect(returnLoan).toHaveBeenCalledWith(1, {
      items: [
        {
          equipmentId: 1,
          lines: [
            { condition: 'DANADO', quantity: 2, notes: 'Golpe' },
            { condition: 'PERDIDO', quantity: 1, notes: 'Extraviado' },
          ],
        },
        { equipmentId: 2, lines: [{ condition: 'BUENO', quantity: 1 }] },
      ],
    });
    expect(el('return-affected-1')).not.toBeNull();
    expect(text('return-affected-loan-9')).toContain('Luis');
    expect(el('return-affected-1')?.querySelector('button')).toBeNull();
  });

  it('no avisa del inventario si solo hay desperfectos', () => {
    setup();
    click('return-start-1');
    type('return-good-1-1', '2');
    type('return-defective-1-1', '1');
    type('return-notes-1-1', 'Rayado');
    click('return-review-1');
    expect(el('return-prompt-1')).not.toBeNull();
    expect(el('return-inventory-warning-1')).toBeNull();
  });

  it('traduce un 409 y ofrece actualizar la lista', () => {
    returnLoan.mockReturnValue(throwError(() => new ApiError('x', 409, 'LOAN_NOT_DELIVERED')));
    setup();
    click('return-start-1');
    click('return-review-1');
    click('return-confirm-1');
    expect(text('return-error-1')).toContain('El préstamo no ha sido entregado');
    expect(el('return-error-1')?.getAttribute('role')).toBe('alert');
    listInbox.mockClear();
    click('return-refresh-1');
    expect(listInbox).toHaveBeenCalled();
  });

  it('vuelve al formulario ante un 400 de desajuste de cantidades', () => {
    returnLoan.mockReturnValue(
      throwError(() => new ApiError('x', 400, 'RETURN_QUANTITIES_MISMATCH')),
    );
    setup();
    click('return-start-1');
    click('return-review-1');
    click('return-confirm-1');
    expect(text('return-error-1')).toContain('no coinciden con las prestadas');
    expect(el('return-form-1')).not.toBeNull();
  });
});
