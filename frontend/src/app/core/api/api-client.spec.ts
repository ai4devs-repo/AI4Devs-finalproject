import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';

import { ApiClient } from './api-client';

describe('ApiClient', () => {
  let client: ApiClient;
  let httpMock: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    client = TestBed.inject(ApiClient);
    httpMock = TestBed.inject(HttpTestingController);
  });

  afterEach(() => httpMock.verify());

  it('antepone apiUrl a la ruta', () => {
    client.get<unknown>('/equipment').subscribe();
    const req = httpMock.expectOne('/api/equipment');
    expect(req.request.method).toBe('GET');
    req.flush({});
  });

  it('acepta rutas sin barra inicial', () => {
    client.post<unknown, { a: number }>('auth/login', { a: 1 }).subscribe();
    httpMock.expectOne('/api/auth/login').flush({});
  });

  it('omite parámetros vacíos', () => {
    client
      .get<unknown>('/equipment', { q: 'cámara', page: 0, categoryId: undefined, x: '' })
      .subscribe();
    const req = httpMock.expectOne((r) => r.url === '/api/equipment');
    expect(req.request.params.get('q')).toBe('cámara');
    expect(req.request.params.get('page')).toBe('0');
    expect(req.request.params.has('categoryId')).toBe(false);
    expect(req.request.params.has('x')).toBe(false);
    req.flush({});
  });
});
