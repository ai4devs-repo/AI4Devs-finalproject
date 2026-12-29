import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';

import { LoanApiService } from './loan-api.service';
import { LoanRequest } from './models/loan.models';

describe('LoanApiService', () => {
  let service: LoanApiService;
  let httpMock: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    service = TestBed.inject(LoanApiService);
    httpMock = TestBed.inject(HttpTestingController);
  });

  afterEach(() => httpMock.verify());

  it('crea la solicitud con POST /api/loans', () => {
    const body: LoanRequest = {
      startDate: '2026-11-10',
      endDate: '2026-11-12',
      items: [{ equipmentId: 3, quantity: 2 }],
    };
    service.create(body).subscribe();
    const req = httpMock.expectOne('/api/loans');
    expect(req.request.method).toBe('POST');
    expect(req.request.body).toEqual(body);
    req.flush({});
  });

  it('lista mis préstamos con paginación, orden y estado', () => {
    service.listMine({ status: 'RECHAZADO' }, 1, 10).subscribe();
    const req = httpMock.expectOne((r) => r.url === '/api/loans/mine');
    expect(req.request.params.get('status')).toBe('RECHAZADO');
    expect(req.request.params.get('page')).toBe('1');
    expect(req.request.params.get('size')).toBe('10');
    expect(req.request.params.get('sort')).toBe('startDate,desc');
    req.flush({});
  });

  it('omite el estado cuando no hay filtro', () => {
    service.listMine({ status: null }, 0, 10).subscribe();
    const req = httpMock.expectOne((r) => r.url === '/api/loans/mine');
    expect(req.request.params.has('status')).toBe(false);
    req.flush({});
  });

  it('consulta el detalle y la elegibilidad', () => {
    service.getById(7).subscribe();
    httpMock.expectOne('/api/loans/7').flush({});
    service.getEligibility().subscribe();
    httpMock.expectOne('/api/loans/mine/eligibility').flush({});
  });

  it('lista la bandeja con estado, fechas, orden y paginación', () => {
    service
      .listInbox({ status: 'SOLICITADO', from: '2026-11-01', to: null, sort: 'createdAt' }, 2, 20)
      .subscribe();
    const req = httpMock.expectOne((r) => r.url === '/api/loans');
    expect(req.request.method).toBe('GET');
    expect(req.request.params.get('status')).toBe('SOLICITADO');
    expect(req.request.params.get('from')).toBe('2026-11-01');
    expect(req.request.params.has('to')).toBe(false);
    expect(req.request.params.get('sort')).toBe('createdAt');
    expect(req.request.params.get('page')).toBe('2');
    expect(req.request.params.get('size')).toBe('20');
    req.flush({});
  });

  it('aprueba sin cuerpo y rechaza con motivo', () => {
    service.approve(5).subscribe();
    const approval = httpMock.expectOne('/api/loans/5/approval');
    expect(approval.request.method).toBe('POST');
    approval.flush({});
    service.reject(5, 'Equipo reservado').subscribe();
    const rejection = httpMock.expectOne('/api/loans/5/rejection');
    expect(rejection.request.body).toEqual({ reason: 'Equipo reservado' });
    rejection.flush({});
  });

  it('registra la entrega con POST sin datos', () => {
    service.deliver(7).subscribe();
    const req = httpMock.expectOne('/api/loans/7/delivery');
    expect(req.request.method).toBe('POST');
    req.flush({});
  });

  it('registra la devolución con POST y el cuerpo por equipo', () => {
    const body = {
      items: [{ equipmentId: 1, lines: [{ condition: 'BUENO' as const, quantity: 2 }] }],
    };
    service.returnLoan(7, body).subscribe();
    const req = httpMock.expectOne('/api/loans/7/return');
    expect(req.request.method).toBe('POST');
    expect(req.request.body).toEqual(body);
    req.flush({});
  });
});
