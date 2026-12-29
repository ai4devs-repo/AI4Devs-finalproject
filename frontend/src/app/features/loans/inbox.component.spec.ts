import { Mock, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { of, throwError } from 'rxjs';

import { ApiError } from '../../core/errors/api-error';
import { InboxComponent } from './inbox.component';
import { LoanApiService } from './loan-api.service';
import { LoanSummaryResponse } from './models/loan.models';

const loan = (id: number): LoanSummaryResponse => ({
  id,
  status: 'SOLICITADO',
  startDate: '2026-11-10',
  endDate: '2026-11-12',
  requester: 'Ana',
  items: [{ equipmentId: 1, name: 'Trípode', quantity: 2 }],
  closureNote: null,
  createdAt: '2026-11-01T10:00:00-05:00',
});

const pageOf = (content: LoanSummaryResponse[], page = 0, totalPages = 1) => ({
  content,
  page,
  size: 20,
  totalElements: content.length,
  totalPages,
});

describe('InboxComponent', () => {
  let fixture: ComponentFixture<InboxComponent>;
  let listInbox: Mock;

  const el = <T extends HTMLElement>(id: string): T | null =>
    fixture.nativeElement.querySelector(`[data-testid="${id}"]`);
  const text = (id: string): string => el(id)?.textContent?.replace(/\s+/g, ' ').trim() ?? '';
  const setup = (): void => {
    TestBed.configureTestingModule({
      providers: [{ provide: LoanApiService, useValue: { listInbox } }],
    });
    fixture = TestBed.createComponent(InboxComponent);
    fixture.detectChanges();
  };

  beforeEach(() => {
    listInbox = vi.fn();
  });

  it('carga por defecto las solicitudes SOLICITADO ordenadas por fecha de inicio', () => {
    listInbox.mockReturnValue(of(pageOf([loan(1), loan(2)])));
    setup();
    expect(listInbox).toHaveBeenCalledWith(
      { status: 'SOLICITADO', from: null, to: null, sort: 'startDate' },
      0,
      20,
    );
    expect(el('inbox-card-1')).not.toBeNull();
    expect(el('inbox-card-2')).not.toBeNull();
    expect(text('inbox-total')).toBe('2 solicitudes');
  });

  it('presenta las solicitudes en una tabla semántica con cinco columnas', () => {
    listInbox.mockReturnValue(of(pageOf([loan(1), loan(2)])));
    setup();
    const root: HTMLElement = fixture.nativeElement;
    const table = root.querySelector('table.table-stack');
    expect(table?.getAttribute('aria-label')).toBe('Solicitudes');
    const headers = Array.from(root.querySelectorAll('thead th[scope="col"]')).map((h) =>
      h.textContent?.trim(),
    );
    expect(headers).toEqual(['Solicitante', 'Fechas', 'Equipos', 'Estado', 'Acciones']);
    const rows = root.querySelectorAll('[data-testid="inbox-list"] > tr');
    expect(rows.length).toBe(2);
    expect(rows[0].getAttribute('data-testid')).toBe('inbox-card-1');
    expect(rows[0].querySelector('th[scope="row"]')).not.toBeNull();
    const labels = Array.from(rows[0].querySelectorAll('td')).map((c) =>
      c.getAttribute('data-label'),
    );
    expect(labels).toEqual(['Fechas', 'Equipos', 'Estado', 'Acciones']);
  });

  it('muestra el estado vacío', () => {
    listInbox.mockReturnValue(of(pageOf([])));
    setup();
    expect(text('inbox-empty')).toContain('No hay solicitudes');
    expect(fixture.nativeElement.querySelector('table')).toBeNull();
  });

  it('muestra el error y reintenta', () => {
    listInbox.mockReturnValueOnce(throwError(() => new ApiError('Fallo del servidor', 500, 'X')));
    listInbox.mockReturnValueOnce(of(pageOf([loan(1)])));
    setup();
    expect(text('inbox-error')).toContain('Fallo del servidor');
    el('inbox-retry')?.click();
    fixture.detectChanges();
    expect(el('inbox-card-1')).not.toBeNull();
  });

  it('usa un único h1 como título de la pantalla', () => {
    listInbox.mockReturnValue(of(pageOf([loan(1)])));
    setup();
    const headings = fixture.nativeElement.querySelectorAll('h1');
    expect(headings.length).toBe(1);
    expect(headings[0].textContent).toContain('Bandeja de solicitudes');
  });

  it('pagina hacia adelante y atrás', () => {
    listInbox.mockReturnValue(of(pageOf([loan(1)], 0, 2)));
    setup();
    expect(text('inbox-page-info')).toBe('Página 1 de 2');
    expect(el<HTMLButtonElement>('inbox-prev')?.disabled).toBe(true);
    el('inbox-next')?.click();
    expect(listInbox).toHaveBeenLastCalledWith(expect.anything(), 1, 20);
  });

  it('aplica filtros y reinicia la página', () => {
    listInbox.mockReturnValue(of(pageOf([loan(1)], 0, 2)));
    setup();
    el('inbox-next')?.click();
    fixture.componentInstance.filters.patchValue({ status: 'APROBADO', from: '2026-11-01' });
    fixture.componentInstance.applyFilters();
    expect(listInbox).toHaveBeenLastCalledWith(
      { status: 'APROBADO', from: '2026-11-01', to: null, sort: 'startDate' },
      0,
      20,
    );
  });

  it('no consulta si el rango de fechas está invertido', () => {
    listInbox.mockReturnValue(of(pageOf([loan(1)])));
    setup();
    listInbox.mockClear();
    fixture.componentInstance.filters.patchValue({ from: '2026-11-10', to: '2026-11-01' });
    fixture.componentInstance.applyFilters();
    fixture.detectChanges();
    expect(listInbox).not.toHaveBeenCalled();
    expect(el('inbox-range-error')).not.toBeNull();
    expect(el('inbox-range-error')?.getAttribute('role')).toBe('alert');
    expect(el('inbox-to')?.getAttribute('aria-invalid')).toBe('true');
  });
});
