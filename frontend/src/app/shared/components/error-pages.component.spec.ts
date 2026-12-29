import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';

import { AccessDeniedComponent } from './access-denied.component';
import { NotFoundComponent } from './not-found.component';

describe('Páginas de error de navegación', () => {
  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideRouter([])] });
  });

  it('acceso denegado conserva mensaje, explicación y enlace al catálogo', async () => {
    const fixture = TestBed.createComponent(AccessDeniedComponent);
    await fixture.whenStable();
    const root = fixture.nativeElement as HTMLElement;
    const text = (id: string): string | undefined =>
      root.querySelector(`[data-testid="${id}"]`)?.textContent?.trim();
    expect(root.querySelector('h1')?.textContent).toBe('Acceso denegado');
    expect(root.querySelector('[data-testid="access-denied-message"]')?.getAttribute('role')).toBe(
      'alert',
    );
    expect(text('access-denied-message')).toBe('Acceso denegado');
    expect(text('access-denied-detail')).toBe('No tienes permiso para ver esta página.');
    const home = root.querySelector('[data-testid="access-denied-home"]');
    expect(home?.textContent?.trim()).toBe('Ir al catálogo');
    expect(home?.getAttribute('href')).toBe('/catalog');
  });

  it('no encontrada conserva título, explicación y enlace al catálogo', async () => {
    const fixture = TestBed.createComponent(NotFoundComponent);
    await fixture.whenStable();
    const root = fixture.nativeElement as HTMLElement;
    expect(root.querySelector('h1')?.textContent).toBe('Página no encontrada');
    expect(root.textContent).toContain('La dirección que buscas no existe.');
    expect(root.querySelector('[data-testid="not-found-home"]')?.getAttribute('href')).toBe(
      '/catalog',
    );
  });
});
