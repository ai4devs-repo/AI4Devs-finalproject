import { Mock, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { of, throwError } from 'rxjs';

import { ApiError } from '../../core/errors/api-error';
import { InboxLoanCardComponent } from './inbox-loan-card.component';
import { LoanApiService } from './loan-api.service';
import { LoanResponse, LoanSummaryResponse } from './models/loan.models';

const summary: LoanSummaryResponse = {
  id: 7,
  status: 'SOLICITADO',
  startDate: '2026-11-10',
  endDate: '2026-11-12',
  requester: 'Ana Pérez',
  items: [{ equipmentId: 1, name: 'Trípode', quantity: 2 }],
  closureNote: null,
  createdAt: '2026-11-01T10:00:00-05:00',
};

const full = (over: Partial<LoanResponse>): LoanResponse => ({
  id: 7,
  status: 'APROBADO',
  startDate: '2026-11-10',
  endDate: '2026-11-12',
  effectiveEndDate: null,
  requester: 'Ana Pérez',
  items: [],
  pickupDeadline: '2026-11-10T10:00:00-05:00',
  closureNote: null,
  createdAt: '2026-11-01T10:00:00-05:00',
  ...over,
});

describe('InboxLoanCardComponent', () => {
  let fixture: ComponentFixture<InboxLoanCardComponent>;
  let approve: Mock;
  let reject: Mock;

  const el = <T extends HTMLElement>(id: string): T | null =>
    fixture.nativeElement.querySelector(`[data-testid="${id}"]`);
  const text = (id: string): string => el(id)?.textContent?.replace(/\s+/g, ' ').trim() ?? '';
  const click = (id: string): void => {
    el(id)?.click();
    fixture.detectChanges();
  };
  const type = (id: string, value: string): void => {
    const input = el<HTMLTextAreaElement>(id)!;
    input.value = value;
    input.dispatchEvent(new Event('input'));
    fixture.detectChanges();
  };
  const apiError = (status: number, code: string, extra: Partial<ApiError> = {}): ApiError =>
    Object.assign(new ApiError('mensaje backend', status, code), extra);

  beforeEach(() => {
    approve = vi.fn();
    reject = vi.fn();
    TestBed.configureTestingModule({
      providers: [{ provide: LoanApiService, useValue: { approve, reject } }],
    });
    fixture = TestBed.createComponent(InboxLoanCardComponent);
    fixture.componentRef.setInput('loan', summary);
    fixture.detectChanges();
  });

  it('muestra solicitante, fechas y equipos', () => {
    expect(text('inbox-requester-7')).toContain('Ana Pérez');
    expect(text('inbox-dates-7')).toContain('10/11/2026');
    expect(text('inbox-item-7-1')).toBe('Trípode x 2');
  });

  it('pide confirmación inline antes de aprobar y permite cancelar', () => {
    click('inbox-approve-7');
    expect(el('inbox-approve-prompt-7')).not.toBeNull();
    expect(approve).not.toHaveBeenCalled();
    click('inbox-approve-cancel-7');
    expect(el('inbox-approve-7')).not.toBeNull();
  });

  it('aprueba y muestra el plazo de recogida', () => {
    approve.mockReturnValue(
      of(
        full({
          approvedAt: '2026-11-09T09:30:00-05:00',
          statusHistory: [
            {
              fromStatus: null,
              toStatus: 'SOLICITADO',
              changedAt: '2026-11-01T10:00:00-05:00',
              changedBy: 'Ana Pérez',
            },
            {
              fromStatus: 'SOLICITADO',
              toStatus: 'APROBADO',
              changedAt: '2026-11-09T09:30:00-05:00',
              changedBy: 'Carla Encargada',
            },
          ],
        }),
      ),
    );
    click('inbox-approve-7');
    click('inbox-approve-confirm-7');
    expect(approve).toHaveBeenCalledWith(7);
    expect(el('inbox-approved-7')).not.toBeNull();
    expect(text('inbox-pickup-7')).toContain('Plazo de recogida');
    expect(text('inbox-approver-7')).toContain('Aprobada por Carla Encargada el');
    expect(text('inbox-status-7')).toBe('Aprobado');
    expect(el('inbox-approve-7')).toBeNull();
  });

  it.each([
    ['OUTSIDE_APPROVAL_HOURS', 'Las aprobaciones se hacen de 8:00 AM a 5:00 PM', false],
    ['LOAN_NOT_PENDING', 'Solo se resuelven solicitudes pendientes', true],
    ['LOAN_ALREADY_STARTED', 'ya inició', true],
    ['LOAN_ALREADY_ENDED', 'ya terminó', true],
    ['EQUIPMENT_UNAVAILABLE', 'Equipo no disponible', false],
    ['CONCURRENT_MODIFICATION', 'cambió', true],
  ])('muestra el error 409 %s', (code, fragment, stale) => {
    approve.mockReturnValue(throwError(() => apiError(409, code)));
    click('inbox-approve-7');
    click('inbox-approve-confirm-7');
    expect(text('inbox-error-7')).toContain(fragment);
    expect(el('inbox-refresh-7') !== null).toBe(stale);
  });

  it('detalla las unidades insuficientes por equipo', () => {
    approve.mockReturnValue(
      throwError(() =>
        apiError(409, 'INSUFFICIENT_UNITS', {
          items: [{ equipmentId: 1, name: 'Trípode', requested: 2, available: 1 }],
        }),
      ),
    );
    click('inbox-approve-7');
    click('inbox-approve-confirm-7');
    expect(text('inbox-error-7')).toContain('Unidades insuficientes');
    expect(text('inbox-shortages-7')).toContain('Trípode: pide 2 y hay 1 disponibles');
  });

  it('emite refresh desde el aviso de solicitud desactualizada', () => {
    const spy = vi.fn();
    fixture.componentInstance.refresh.subscribe(spy);
    approve.mockReturnValue(throwError(() => apiError(409, 'LOAN_NOT_PENDING')));
    click('inbox-approve-7');
    click('inbox-approve-confirm-7');
    click('inbox-refresh-7');
    expect(spy).toHaveBeenCalled();
  });

  it('valida el motivo de rechazo (10 a 250 caracteres) sin llamar al servicio', () => {
    click('inbox-reject-7');
    type('inbox-reason-7', 'corto');
    click('inbox-reject-confirm-7');
    expect(text('inbox-reason-error-7')).toBe('El motivo debe tener entre 10 y 250 caracteres');
    type('inbox-reason-7', ' '.repeat(5) + 'a'.repeat(5) + ' '.repeat(5));
    click('inbox-reject-confirm-7');
    expect(reject).not.toHaveBeenCalled();
  });

  it('enfoca el motivo inválido y lo enlaza con su error', async () => {
    document.body.appendChild(fixture.nativeElement);
    click('inbox-reject-7');
    click('inbox-reject-confirm-7');
    await fixture.whenStable();
    const reason = el<HTMLTextAreaElement>('inbox-reason-7')!;
    expect(reason.getAttribute('aria-invalid')).toBe('true');
    expect(reason.getAttribute('aria-describedby')).toBe('inbox-reason-error-7');
    expect(document.activeElement).toBe(reason);
    fixture.nativeElement.remove();
  });

  it('anuncia el error de la tarjeta con un único role="alert"', () => {
    approve.mockReturnValue(throwError(() => apiError(409, 'LOAN_NOT_PENDING')));
    click('inbox-approve-7');
    click('inbox-approve-confirm-7');
    const alerts = fixture.nativeElement.querySelectorAll('[role="alert"]');
    expect(alerts.length).toBe(1);
    expect(alerts[0].getAttribute('data-testid')).toBe('inbox-error-7');
    expect(alerts[0].classList).toContain('alert-error');
  });

  it('rechaza con el motivo recortado', () => {
    reject.mockReturnValue(
      of(full({ status: 'RECHAZADO', pickupDeadline: null, closureNote: 'Equipo reservado' })),
    );
    click('inbox-reject-7');
    type('inbox-reason-7', '  Equipo reservado  ');
    click('inbox-reject-confirm-7');
    expect(reject).toHaveBeenCalledWith(7, 'Equipo reservado');
    expect(text('inbox-rejected-7')).toContain('Motivo: Equipo reservado');
    expect(text('inbox-status-7')).toBe('Rechazado');
  });

  it('muestra el error del campo reason devuelto por el backend', () => {
    reject.mockReturnValue(
      throwError(() =>
        apiError(400, 'VALIDATION_ERROR', {
          fieldErrors: [
            { field: 'reason', message: 'El motivo debe tener entre 10 y 250 caracteres' },
          ],
        }),
      ),
    );
    click('inbox-reject-7');
    type('inbox-reason-7', 'Motivo suficiente');
    click('inbox-reject-confirm-7');
    expect(text('inbox-reason-error-7')).toContain('entre 10 y 250');
  });

  it('no ofrece acciones si la solicitud no está pendiente', () => {
    fixture = TestBed.createComponent(InboxLoanCardComponent);
    fixture.componentRef.setInput('loan', {
      ...summary,
      status: 'RECHAZADO',
      closureNote: 'No recogido',
    });
    fixture.detectChanges();
    expect(el('inbox-approve-7')).toBeNull();
    expect(text('inbox-reason-text-7')).toContain('No recogido');
  });
});
