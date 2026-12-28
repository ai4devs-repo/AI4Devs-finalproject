import { TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';

import { routes } from './app.routes';

describe('rutas perezosas', () => {
  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideRouter(routes)] });
  });

  const cases: [string, string][] = [
    ['/login', 'page-login'],
    ['/register', 'page-register'],
    ['/catalog', 'page-search'],
    ['/inventory', 'page-inventory'],
    ['/loans/new', 'page-loan-request'],
    ['/loans/mine', 'page-my-requests'],
    ['/loans/inbox', 'page-inbox'],
    ['/loans/returns', 'page-returns'],
    ['/no-existe', 'page-not-found'],
  ];

  it.each(cases)('carga %s', async (url, testId) => {
    const harness = await RouterTestingHarness.create();
    await harness.navigateByUrl(url);
    expect(
      (harness.routeNativeElement as HTMLElement).querySelector(`[data-testid="${testId}"]`),
    ).not.toBeNull();
  });

  it('redirige la raíz al catálogo y /loans a mis solicitudes', async () => {
    const harness = await RouterTestingHarness.create();
    await harness.navigateByUrl('/');
    expect(TestBed.inject(Router).url).toBe('/catalog');
    await harness.navigateByUrl('/loans');
    expect(TestBed.inject(Router).url).toBe('/loans/mine');
  });
});
