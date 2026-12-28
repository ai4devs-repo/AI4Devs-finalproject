import { HttpClient, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';

import { ApiError } from './api-error';
import { errorInterceptor } from './error.interceptor';

describe('errorInterceptor', () => {
  let http: HttpClient;
  let httpMock: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([errorInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    http = TestBed.inject(HttpClient);
    httpMock = TestBed.inject(HttpTestingController);
  });

  afterEach(() => httpMock.verify());

  it('convierte un ProblemDetail en ApiError con el detail en español', () => {
    let captured: unknown;
    http.get('/api/loans/1').subscribe({ error: (e: unknown) => (captured = e) });
    httpMock.expectOne('/api/loans/1').flush(
      {
        type: 't',
        title: 'Préstamo no encontrado',
        status: 404,
        detail: 'Préstamo no encontrado',
        instance: '/api/loans/1',
        code: 'LOAN_NOT_FOUND',
        requestId: 'r1',
        timestamp: 'x',
      },
      { status: 404, statusText: 'Not Found' },
    );
    expect(captured).toBeInstanceOf(ApiError);
    const error = captured as ApiError;
    expect(error.message).toBe('Préstamo no encontrado');
    expect(error.code).toBe('LOAN_NOT_FOUND');
    expect(error.status).toBe(404);
  });

  it('no altera las respuestas exitosas', () => {
    let body: unknown;
    http.get('/api/ok').subscribe((b) => (body = b));
    httpMock.expectOne('/api/ok').flush({ ok: true });
    expect(body).toEqual({ ok: true });
  });
});
