import { HttpClient, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { vi } from 'vitest';

import { errorInterceptor } from '../errors/error.interceptor';
import { ApiError } from '../errors/api-error';
import { authInterceptor } from './auth.interceptor';
import { AuthService } from './auth.service';
import { AuthResponse } from './models/auth.models';

const session = (token: string): AuthResponse => ({
  accessToken: token,
  tokenType: 'Bearer',
  expiresAt: '2026-11-03T14:37:00-05:00',
  sessionExpiresAt: '2026-11-03T15:22:00-05:00',
  user: { id: 7, fullName: 'Ana Pérez', role: 'ESTUDIANTE' },
});

const unauthorized = (code: string, detail: string) => ({
  body: {
    code,
    detail,
    status: 401,
    title: detail,
    type: 't',
    instance: '/',
    requestId: 'r',
    timestamp: 't',
  },
  opts: { status: 401, statusText: 'Unauthorized' },
});

describe('authInterceptor', () => {
  let http: HttpClient;
  let ctrl: HttpTestingController;
  let auth: AuthService;
  let navigate: ReturnType<typeof vi.fn>;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([errorInterceptor, authInterceptor])),
        provideHttpClientTesting(),
        provideRouter([]),
      ],
    });
    http = TestBed.inject(HttpClient);
    ctrl = TestBed.inject(HttpTestingController);
    auth = TestBed.inject(AuthService);
    navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    auth.login({ email: 'a', password: 'b' }).subscribe();
    ctrl.expectOne('/api/auth/login').flush(session('old'));
  });

  afterEach(() => ctrl.verify());

  it('agrega el Bearer a las peticiones de la API', () => {
    http.get('/api/equipment').subscribe();
    const req = ctrl.expectOne('/api/equipment');
    expect(req.request.headers.get('Authorization')).toBe('Bearer old');
    req.flush({});
  });

  it('no agrega Bearer a login ni a URLs ajenas a la API', () => {
    http.post('/api/auth/login', {}).subscribe();
    expect(ctrl.expectOne('/api/auth/login').request.headers.has('Authorization')).toBe(false);
    http.get('/otra/cosa').subscribe();
    const other = ctrl.expectOne('/otra/cosa');
    expect(other.request.headers.has('Authorization')).toBe(false);
    other.flush({});
  });

  it('ante 401 hace un refresh y reintenta con el token nuevo', () => {
    let result: unknown;
    http.get('/api/equipment').subscribe((value) => (result = value));
    const failed = unauthorized('UNAUTHENTICATED', 'Debes iniciar sesión');
    ctrl.expectOne('/api/equipment').flush(failed.body, failed.opts);
    ctrl.expectOne('/api/auth/refresh').flush(session('new'));
    const retry = ctrl.expectOne('/api/equipment');
    expect(retry.request.headers.get('Authorization')).toBe('Bearer new');
    retry.flush({ ok: true });
    expect(result).toEqual({ ok: true });
    expect(navigate).not.toHaveBeenCalled();
  });

  it('varias peticiones con 401 comparten un único refresh', () => {
    http.get('/api/a').subscribe();
    http.get('/api/b').subscribe();
    const failed = unauthorized('UNAUTHENTICATED', 'Debes iniciar sesión');
    ctrl.expectOne('/api/a').flush(failed.body, failed.opts);
    ctrl.expectOne('/api/b').flush(failed.body, failed.opts);
    ctrl.expectOne('/api/auth/refresh').flush(session('new'));
    ctrl.expectOne('/api/a').flush({});
    ctrl.expectOne('/api/b').flush({});
  });

  it('si el refresh falla cierra la sesión local y va a /login', () => {
    let error: unknown;
    http.get('/api/equipment').subscribe({ error: (e: unknown) => (error = e) });
    const failed = unauthorized('UNAUTHENTICATED', 'Debes iniciar sesión');
    ctrl.expectOne('/api/equipment').flush(failed.body, failed.opts);
    const expired = unauthorized('SESSION_EXPIRED', 'Tu sesión expiró. Inicia sesión de nuevo');
    ctrl.expectOne('/api/auth/refresh').flush(expired.body, expired.opts);
    expect(auth.authenticated()).toBe(false);
    expect(auth.sessionMessage()).toBe('Tu sesión expiró. Inicia sesión de nuevo');
    expect(navigate).toHaveBeenCalledWith(['/login']);
    expect(error).toBeInstanceOf(ApiError);
  });

  it('el reintento no se repite si vuelve a responder 401', () => {
    http.get('/api/equipment').subscribe({ error: () => undefined });
    const failed = unauthorized('UNAUTHENTICATED', 'Debes iniciar sesión');
    ctrl.expectOne('/api/equipment').flush(failed.body, failed.opts);
    ctrl.expectOne('/api/auth/refresh').flush(session('new'));
    ctrl.expectOne('/api/equipment').flush(failed.body, failed.opts);
    expect(auth.authenticated()).toBe(false);
    expect(navigate).toHaveBeenCalledWith(['/login']);
  });

  it.each([
    ['SESSION_EXPIRED', 'Tu sesión expiró. Inicia sesión de nuevo'],
    ['SESSION_REPLACED', 'Tu sesión fue cerrada porque iniciaste sesión en otro lugar'],
    ['SESSION_INVALIDATED', 'Tu sesión ya no es válida. Inicia sesión de nuevo'],
  ])('%s cierra la sesión sin intentar renovar', (code, detail) => {
    http.get('/api/equipment').subscribe({ error: () => undefined });
    const failed = unauthorized(code, detail);
    ctrl.expectOne('/api/equipment').flush(failed.body, failed.opts);
    ctrl.expectNone('/api/auth/refresh');
    expect(auth.authenticated()).toBe(false);
    expect(auth.sessionMessage()).toBe(detail);
    expect(navigate).toHaveBeenCalledWith(['/login']);
  });

  it('si el refresh responde 403 cierra la sesión local y va a /login', () => {
    let error: unknown;
    http.get('/api/equipment').subscribe({ error: (e: unknown) => (error = e) });
    const failed = unauthorized('UNAUTHENTICATED', 'Debes iniciar sesión');
    ctrl.expectOne('/api/equipment').flush(failed.body, failed.opts);
    ctrl
      .expectOne('/api/auth/refresh')
      .flush(
        { code: 'ACCESS_DENIED', detail: 'Acceso denegado', status: 403 },
        { status: 403, statusText: 'Forbidden' },
      );
    expect(auth.authenticated()).toBe(false);
    expect(navigate).toHaveBeenCalledWith(['/login']);
    expect((error as ApiError).status).toBe(403);
  });

  it('un 401 SESSION_INVALIDATED tras renovar cierra la sesión con el motivo del servidor', () => {
    http.get('/api/equipment').subscribe({ error: () => undefined });
    const failed = unauthorized('UNAUTHENTICATED', 'Debes iniciar sesión');
    ctrl.expectOne('/api/equipment').flush(failed.body, failed.opts);
    ctrl.expectOne('/api/auth/refresh').flush(session('new'));
    const invalidated = unauthorized(
      'SESSION_INVALIDATED',
      'Tu sesión ya no es válida. Inicia sesión de nuevo',
    );
    ctrl.expectOne('/api/equipment').flush(invalidated.body, invalidated.opts);
    expect(auth.authenticated()).toBe(false);
    expect(auth.sessionMessage()).toBe('Tu sesión ya no es válida. Inicia sesión de nuevo');
    expect(navigate).toHaveBeenCalledWith(['/login']);
  });

  it('un 403 por rol no renueva ni cierra la sesión', () => {
    let error: unknown;
    http.get('/api/equipment/inventory').subscribe({ error: (e: unknown) => (error = e) });
    ctrl
      .expectOne('/api/equipment/inventory')
      .flush(
        { code: 'ACCESS_DENIED', detail: 'Acceso denegado', status: 403 },
        { status: 403, statusText: 'Forbidden' },
      );
    ctrl.expectNone('/api/auth/refresh');
    expect(auth.authenticated()).toBe(true);
    expect(navigate).not.toHaveBeenCalled();
    expect((error as ApiError).message).toBe('Acceso denegado');
  });

  it('un 401 de login no dispara renovación ni cierre', () => {
    let error: unknown;
    http.post('/api/auth/login', {}).subscribe({ error: (e: unknown) => (error = e) });
    const failed = unauthorized('INVALID_CREDENTIALS', 'Credenciales inválidas');
    ctrl.expectOne('/api/auth/login').flush(failed.body, failed.opts);
    ctrl.expectNone('/api/auth/refresh');
    expect((error as ApiError).message).toBe('Credenciales inválidas');
    expect(auth.authenticated()).toBe(true);
  });
});
