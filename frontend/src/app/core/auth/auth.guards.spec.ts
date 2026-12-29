import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import {
  ActivatedRouteSnapshot,
  CanActivateFn,
  Router,
  RouterStateSnapshot,
  UrlTree,
  provideRouter,
} from '@angular/router';

import { Role } from '../../shared/models/role';
import { authGuard, guestGuard, roleGuard } from './auth.guards';
import { AuthService } from './auth.service';

describe('guards', () => {
  const role = signal<Role | null>(null);
  const authenticated = signal(false);

  const run = (guard: CanActivateFn, url = '/loans/inbox'): boolean | UrlTree =>
    TestBed.runInInjectionContext(() =>
      guard({} as ActivatedRouteSnapshot, { url } as RouterStateSnapshot),
    ) as boolean | UrlTree;

  const serialize = (tree: boolean | UrlTree): string =>
    TestBed.inject(Router).serializeUrl(tree as UrlTree);

  beforeEach(() => {
    role.set(null);
    authenticated.set(false);
    TestBed.configureTestingModule({
      providers: [provideRouter([]), { provide: AuthService, useValue: { role, authenticated } }],
    });
  });

  const login = (r: Role): void => {
    role.set(r);
    authenticated.set(true);
  };

  it('authGuard lleva a /login con returnUrl si no hay sesión', () => {
    expect(serialize(run(authGuard, '/catalog'))).toBe('/login?returnUrl=%2Fcatalog');
  });

  it('authGuard deja pasar con sesión', () => {
    login('ESTUDIANTE');
    expect(run(authGuard)).toBe(true);
  });

  it('roleGuard sin sesión lleva a /login', () => {
    expect(serialize(run(roleGuard('ENCARGADO')))).toBe('/login?returnUrl=%2Floans%2Finbox');
  });

  it('roleGuard permite el rol y deniega los demás', () => {
    login('ENCARGADO');
    expect(run(roleGuard('ENCARGADO', 'ADMIN'))).toBe(true);
    login('ESTUDIANTE');
    expect(serialize(run(roleGuard('ENCARGADO', 'ADMIN')))).toBe('/access-denied');
  });

  it('guestGuard bloquea login y registro con sesión activa', () => {
    expect(run(guestGuard)).toBe(true);
    login('ADMIN');
    expect(serialize(run(guestGuard))).toBe('/catalog');
  });
});
