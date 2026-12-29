import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { of } from 'rxjs';
import { vi } from 'vitest';

import { Role } from '../../shared/models/role';
import { AuthService } from '../auth/auth.service';
import { UnreadCountService } from '../notifications/unread-count.service';
import { LayoutComponent } from './layout.component';

describe('LayoutComponent', () => {
  const user = signal<{ id: number; fullName: string; role: Role } | null>(null);
  const logout = vi.fn();
  const unread = signal(0);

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
    unread.set(0);
    logout.mockReset();
    logout.mockReturnValue(of(undefined));
    TestBed.configureTestingModule({
      imports: [LayoutComponent],
      providers: [
        provideRouter([]),
        { provide: UnreadCountService, useValue: { count: unread } },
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

  it('la campana sin alertas no muestra contador y no usa el prefijo nav-', async () => {
    const root = await render('ESTUDIANTE');
    const bell = root.querySelector('[data-testid="notifications-bell"]');
    expect(bell?.getAttribute('aria-label')).toBe('Alertas, sin alertas nuevas');
    expect(bell?.getAttribute('href')).toBe('/notifications');
    expect(root.querySelector('[data-testid="notifications-unread-count"]')).toBeNull();
  });

  it('la campana expone el conteo en el nombre accesible', async () => {
    unread.set(3);
    const root = await render('ENCARGADO');
    expect(
      root.querySelector('[data-testid="notifications-bell"]')?.getAttribute('aria-label'),
    ).toBe('Alertas, 3 sin leer');
    expect(
      root.querySelector('[data-testid="notifications-unread-count"]')?.textContent?.trim(),
    ).toBe('3');
  });

  it('sin sesión no hay campana', async () => {
    const root = await render(null);
    expect(root.querySelector('[data-testid="notifications-bell"]')).toBeNull();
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

  it('el menú compacto abre y cierra sin duplicar la navegación', async () => {
    const fixture = TestBed.createComponent(LayoutComponent);
    user.set({ id: 1, fullName: 'Ana Pérez', role: 'ESTUDIANTE' });
    await fixture.whenStable();
    const root = fixture.nativeElement as HTMLElement;
    const toggle = root.querySelector('[data-testid="menu-toggle"]') as HTMLButtonElement;
    const nav = root.querySelector('[data-testid="main-nav"]') as HTMLElement;
    expect(toggle.getAttribute('aria-expanded')).toBe('false');
    expect(nav.classList.contains('open')).toBe(false);
    toggle.click();
    await fixture.whenStable();
    expect(toggle.getAttribute('aria-expanded')).toBe('true');
    expect(nav.classList.contains('open')).toBe(true);
    (root.querySelector('[data-testid="nav-catalog"]') as HTMLElement).dispatchEvent(
      new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }),
    );
    await fixture.whenStable();
    expect(toggle.getAttribute('aria-expanded')).toBe('false');
    expect(links(root)).toEqual(['nav-catalog', 'nav-loans']);
  });

  it('"Saltar al contenido" enfoca el contenido principal sin navegar', async () => {
    const root = await render(null);
    const skip = root.querySelector('[data-testid="skip-link"]') as HTMLAnchorElement;
    const main = root.querySelector('[data-testid="main-content"]') as HTMLElement;
    expect(main.id).toBe('main-content');
    expect(main.getAttribute('tabindex')).toBe('-1');
    const event = new MouseEvent('click', { bubbles: true, cancelable: true });
    skip.dispatchEvent(event);
    expect(event.defaultPrevented).toBe(true);
    expect(document.activeElement).toBe(main);
  });
});
