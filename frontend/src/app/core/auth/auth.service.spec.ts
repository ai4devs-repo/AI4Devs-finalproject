import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';

import { AuthService } from './auth.service';
import { AuthResponse } from './models/auth.models';

const response = (role: 'ESTUDIANTE' | 'ADMIN' = 'ESTUDIANTE', token = 'tok-1'): AuthResponse => ({
  accessToken: token,
  tokenType: 'Bearer',
  expiresAt: '2026-11-03T14:37:00-05:00',
  sessionExpiresAt: '2026-11-03T15:22:00-05:00',
  user: { id: 7, fullName: 'Ana Pérez', role },
});

describe('AuthService', () => {
  let service: AuthService;
  let http: HttpTestingController;

  beforeEach(() => {
    localStorage.clear();
    sessionStorage.clear();
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    service = TestBed.inject(AuthService);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('arranca sin sesión', () => {
    expect(service.authenticated()).toBe(false);
    expect(service.user()).toBeNull();
    expect(service.role()).toBeNull();
  });

  it('login guarda el token solo en memoria y expone usuario y rol', () => {
    service.login({ email: 'ana@institucion.edu', password: 'Clave2024' }).subscribe();
    const req = http.expectOne('/api/auth/login');
    expect(req.request.method).toBe('POST');
    expect(req.request.body).toEqual({ email: 'ana@institucion.edu', password: 'Clave2024' });
    req.flush(response());

    expect(service.authenticated()).toBe(true);
    expect(service.role()).toBe('ESTUDIANTE');
    expect(service.user()?.fullName).toBe('Ana Pérez');
    expect(service.accessToken()).toBe('tok-1');
    expect(localStorage.length).toBe(0);
    expect(sessionStorage.length).toBe(0);
  });

  it('login fallido no deja sesión', () => {
    service.login({ email: 'a@x.edu', password: 'mal' }).subscribe({ error: () => undefined });
    http.expectOne('/api/auth/login').flush({}, { status: 401, statusText: 'Unauthorized' });
    expect(service.authenticated()).toBe(false);
  });

  it('refresh comparte una única petición entre llamadas simultáneas', () => {
    service.refresh().subscribe();
    service.refresh().subscribe();
    const req = http.expectOne('/api/auth/refresh');
    req.flush(response('ADMIN', 'tok-2'));
    expect(service.accessToken()).toBe('tok-2');
    expect(service.role()).toBe('ADMIN');

    service.refresh().subscribe();
    http.expectOne('/api/auth/refresh').flush(response());
  });

  it('restoreSession restaura la sesión con 200', async () => {
    const promise = service.restoreSession();
    http.expectOne('/api/auth/refresh').flush(response());
    await promise;
    expect(service.authenticated()).toBe(true);
  });

  it('restoreSession queda sin sesión con 401 y no lanza error', async () => {
    const promise = service.restoreSession();
    http.expectOne('/api/auth/refresh').flush({}, { status: 401, statusText: 'Unauthorized' });
    await expect(promise).resolves.toBeUndefined();
    expect(service.authenticated()).toBe(false);
  });

  it('restoreSession queda sin sesión con 403 (Origin rechazado) y no lanza error', async () => {
    const promise = service.restoreSession();
    http
      .expectOne('/api/auth/refresh')
      .flush(
        { code: 'ACCESS_DENIED', detail: 'Acceso denegado', status: 403 },
        { status: 403, statusText: 'Forbidden' },
      );
    await expect(promise).resolves.toBeUndefined();
    expect(service.authenticated()).toBe(false);
  });

  it('me consulta /auth/me', () => {
    let email = '';
    service.me().subscribe((user) => (email = user.email));
    http
      .expectOne('/api/auth/me')
      .flush({ id: 7, fullName: 'Ana', email: 'ana@institucion.edu', role: 'ESTUDIANTE' });
    expect(email).toBe('ana@institucion.edu');
  });

  it('logout limpia la sesión local aunque el servidor falle', () => {
    service.login({ email: 'a', password: 'b' }).subscribe();
    http.expectOne('/api/auth/login').flush(response());
    service.logout().subscribe();
    http.expectOne('/api/auth/logout').flush({}, { status: 500, statusText: 'Error' });
    expect(service.authenticated()).toBe(false);
    expect(service.user()).toBeNull();
  });

  it('clearSession conserva el mensaje hasta que se consume', () => {
    service.clearSession('Tu sesión expiró. Inicia sesión de nuevo');
    expect(service.sessionMessage()).toBe('Tu sesión expiró. Inicia sesión de nuevo');
    expect(service.consumeSessionMessage()).toBe('Tu sesión expiró. Inicia sesión de nuevo');
    expect(service.consumeSessionMessage()).toBeNull();
  });
});
