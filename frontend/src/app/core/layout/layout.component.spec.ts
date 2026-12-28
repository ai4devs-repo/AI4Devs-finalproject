import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { of } from 'rxjs';
import { vi } from 'vitest';

import { Role } from '../../shared/models/role';
import { AuthService } from '../auth/auth.service';
import { LayoutComponent } from './layout.component';

describe('LayoutComponent', () => {
  const user = signal<{ id: number; fullName: string; role: Role } | null>(null);
  const logout = vi.fn();

  const render = async (role: Role | null): Promise<HTMLElement> => {
    user.set(role ? { id: 1, fullName: 'Ana Pérez', role } : null);
    const fixture = TestBed.createComponent(LayoutComponent);
    await fixture.whenStable();
    return fixture.nativeElement as HTMLElement;
  };

  const links = (root: HTMLElement): string[] =>
    Array.from(root.querySelectorAll('[data-testid^="nav-"]')).map(
      (el) => el.getAttribute('data-testid') ?? '',
    );

  beforeEach(() => {
    logout.mockReset();
    logout.mockReturnValue(of(undefined));
    TestBed.configureTestingModule({
      imports: [LayoutComponent],
      providers: [
        provideRouter([]),
        {
          provide: AuthService,
          useValue: {
            user,
            role: () => user()?.role ?? null,
            authenticated: () => user() !== null,
            logout,
          },
        },
      ],
    });
  });

  it('muestra el título y el contenedor principal', async () => {
    const root = await render(null);
    expect(root.querySelector('[data-testid="app-title"]')?.textContent).toContain('PrestaLab');
    expect(root.querySelector('[data-testid="main-content"]')).not.toBeNull();
  });

  it('sin sesión solo ofrece iniciar sesión y crear cuenta', async () => {
    const root = await render(null);
    expect(links(root)).toEqual(['nav-login', 'nav-register']);
    expect(root.querySelector('[data-testid="logout-button"]')).toBeNull();
  });

  it('ESTUDIANTE ve catálogo y mis préstamos', async () => {
    const root = await render('ESTUDIANTE');
    expect(links(root)).toEqual(['nav-catalog', 'nav-loans']);
    expect(root.querySelector('[data-testid="nav-loans"]')?.getAttribute('href')).toBe(
      '/loans/mine',
    );
  });

  it.each<Role>(['ENCARGADO', 'ADMIN'])(
    '%s ve inventario, bandeja y devoluciones',
    async (role) => {
      const root = await render(role);
      expect(links(root)).toEqual(['nav-catalog', 'nav-inventory', 'nav-inbox', 'nav-returns']);
      expect(root.querySelector('[data-testid="user-role"]')?.textContent).toBe(role);
    },
  );

  it('el botón de cerrar sesión cierra y navega a /login', async () => {
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    const root = await render('ESTUDIANTE');
    expect(root.querySelector('[data-testid="user-name"]')?.textContent).toBe('Ana Pérez');
    (root.querySelector('[data-testid="logout-button"]') as HTMLButtonElement).click();
    expect(logout).toHaveBeenCalled();
    expect(navigate).toHaveBeenCalledWith(['/login']);
  });
});
