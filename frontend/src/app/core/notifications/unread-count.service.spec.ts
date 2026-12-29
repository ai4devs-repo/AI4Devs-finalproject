import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { vi } from 'vitest';

import { BACKGROUND_REQUEST } from '../api/background-request';
import { authInterceptor } from '../auth/auth.interceptor';
import { AuthService } from '../auth/auth.service';
import { errorInterceptor } from '../errors/error.interceptor';
import { UNREAD_POLL_INTERVAL_MS, UnreadCountService } from './unread-count.service';

const URL = '/api/notifications/unread-count';

describe('UnreadCountService', () => {
  let ctrl: HttpTestingController;
  let auth: AuthService;
  let service: UnreadCountService;

  beforeEach(() => {
    vi.useFakeTimers();
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([errorInterceptor, authInterceptor])),
        provideHttpClientTesting(),
        provideRouter([]),
      ],
    });
    ctrl = TestBed.inject(HttpTestingController);
    auth = TestBed.inject(AuthService);
    vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    service = TestBed.inject(UnreadCountService);
    auth.login({ email: 'a', password: 'b' }).subscribe();
    ctrl.expectOne('/api/auth/login').flush({
      accessToken: 't',
      tokenType: 'Bearer',
      expiresAt: 'x',
      sessionExpiresAt: 'y',
      user: { id: 1, fullName: 'Ana', role: 'ESTUDIANTE' },
    });
    TestBed.tick();
  });

  afterEach(() => {
    auth.clearSession();
    TestBed.tick();
    ctrl.verify();
    vi.useRealTimers();
  });

  it('consulta al iniciar sesión y publica el conteo', () => {
    const req = ctrl.expectOne(URL);
    expect(req.request.context.get(BACKGROUND_REQUEST)).toBe(false);
    req.flush({ count: 3 });
    expect(service.count()).toBe(3);
  });

  it('consulta cada 60 s en segundo plano', () => {
    ctrl.expectOne(URL).flush({ count: 1 });
    vi.advanceTimersByTime(UNREAD_POLL_INTERVAL_MS);
    const req = ctrl.expectOne(URL);
    expect(req.request.context.get(BACKGROUND_REQUEST)).toBe(true);
    req.flush({ count: 2 });
    expect(service.count()).toBe(2);
  });

  it('no consulta con la pestaña oculta', () => {
    ctrl.expectOne(URL).flush({ count: 1 });
    vi.spyOn(document, 'hidden', 'get').mockReturnValue(true);
    vi.advanceTimersByTime(UNREAD_POLL_INTERVAL_MS);
    ctrl.expectNone(URL);
    vi.restoreAllMocks();
  });

  it('un 401 del sondeo no renueva el token ni cierra la sesión', () => {
    ctrl.expectOne(URL).flush({ count: 1 });
    vi.advanceTimersByTime(UNREAD_POLL_INTERVAL_MS);
    ctrl
      .expectOne(URL)
      .flush({ code: 'UNAUTHORIZED', detail: 'x' }, { status: 401, statusText: 'Unauthorized' });
    ctrl.expectNone('/api/auth/refresh');
    expect(auth.authenticated()).toBe(true);
    expect(service.count()).toBe(1);
  });

  it('refresh() vuelve a consultar y al cerrar sesión el conteo vuelve a 0', () => {
    ctrl.expectOne(URL).flush({ count: 4 });
    service.refresh();
    ctrl.expectOne(URL).flush({ count: 0 });
    expect(service.count()).toBe(0);
    ctrl.expectNone(URL);
    auth.clearSession();
    TestBed.tick();
    expect(service.count()).toBe(0);
    vi.advanceTimersByTime(UNREAD_POLL_INTERVAL_MS * 2);
    ctrl.expectNone(URL);
  });
});
