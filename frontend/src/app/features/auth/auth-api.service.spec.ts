import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';

import { AuthApiService } from './auth-api.service';

describe('AuthApiService', () => {
  it('registra con POST a /api/auth/register', () => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    const service = TestBed.inject(AuthApiService);
    const httpMock = TestBed.inject(HttpTestingController);
    const body = { fullName: 'Ana', email: 'ana@institucion.edu', password: 'Clave2024' };
    let result: unknown;

    service.register(body).subscribe((r) => (result = r));
    const req = httpMock.expectOne('/api/auth/register');
    expect(req.request.method).toBe('POST');
    expect(req.request.body).toEqual(body);
    req.flush({ id: 1, fullName: 'Ana', email: body.email, role: 'ESTUDIANTE' });

    expect(result).toEqual({ id: 1, fullName: 'Ana', email: body.email, role: 'ESTUDIANTE' });
    httpMock.verify();
  });
});
