import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';

import { routes } from './app.routes';
import { AuthService } from './core/auth/auth.service';
import { Role } from './shared/models/role';

describe('rutas perezosas y guards', () => {
  const role = signal<Role | null>(null);
  const authenticated = signal(false);

  let harness: RouterTestingHarness | null = null;

  const open = async (url: string, as: Role | null): Promise<RouterTestingHarness> => {
    role.set(as);
    authenticated.set(as !== null);
    harness ??= await RouterTestingHarness.create();
    await harness.navigateByUrl(url);
    return harness;
  };

  const has = (harness: RouterTestingHarness, testId: string): boolean =>
    (harness.routeNativeElement as HTMLElement).querySelector(`[data-testid="${testId}"]`) !== null;

  beforeEach(() => {
    harness = null;
    TestBed.configureTestingModule({
      providers: [
        provideRouter(routes),
        {
          provide: AuthService,
          useValue: { role, authenticated, consumeSessionMessage: () => null },
        },
      ],
    });
  });

  const allowed: [string, Role | null, string][] = [
    ['/login', null, 'page-login'],
    ['/register', null, 'page-register'],
    ['/catalog', 'ESTUDIANTE', 'page-search'],
    ['/catalog', 'ENCARGADO', 'page-search'],
    ['/loans/new', 'ESTUDIANTE', 'page-loan-request'],
    ['/loans/mine', 'ESTUDIANTE', 'page-my-requests'],
    ['/inventory', 'ENCARGADO', 'page-inventory'],
    ['/inventory', 'ADMIN', 'page-inventory'],
    ['/loans/inbox', 'ENCARGADO', 'page-inbox'],
    ['/loans/returns', 'ADMIN', 'page-returns'],
    ['/no-existe', null, 'page-not-found'],
  ];

  it.each(allowed)('carga %s como %s', async (url, as, testId) => {
    expect(has(await open(url, as), testId)).toBe(true);
  });

  const denied: [string, Role][] = [
    ['/inventory', 'ESTUDIANTE'],
    ['/loans/inbox', 'ESTUDIANTE'],
    ['/loans/returns', 'ESTUDIANTE'],
    ['/loans/new', 'ENCARGADO'],
    ['/loans/mine', 'ADMIN'],
  ];

  it.each(denied)('deniega %s a %s', async (url, as) => {
    const harness = await open(url, as);
    expect(TestBed.inject(Router).url).toBe('/access-denied');
    expect(has(harness, 'page-access-denied')).toBe(true);
  });

  it.each(['/catalog', '/inventory', '/loans/mine', '/loans/inbox'])(
    'sin sesión %s lleva a /login con returnUrl',
    async (url) => {
      await open(url, null);
      expect(TestBed.inject(Router).url).toBe(`/login?returnUrl=${encodeURIComponent(url)}`);
    },
  );

  it('con sesión, /login lleva al catálogo', async () => {
    await open('/login', 'ESTUDIANTE');
    expect(TestBed.inject(Router).url).toBe('/catalog');
  });

  it('redirige la raíz al catálogo y /loans según el rol', async () => {
    await open('/', 'ESTUDIANTE');
    expect(TestBed.inject(Router).url).toBe('/catalog');
    await open('/loans', 'ESTUDIANTE');
    expect(TestBed.inject(Router).url).toBe('/loans/mine');
    await open('/loans', 'ENCARGADO');
    expect(TestBed.inject(Router).url).toBe('/loans/inbox');
  });
});
