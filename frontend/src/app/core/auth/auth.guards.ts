import { inject } from '@angular/core';
import { CanActivateFn, Router } from '@angular/router';

import { Role } from '../../shared/models/role';
import { AuthService } from './auth.service';

/** Exige sesión; sin ella lleva a /login conservando la ruta pedida. */
export const authGuard: CanActivateFn = (_route, state) => {
  const auth = inject(AuthService);
  if (auth.authenticated()) {
    return true;
  }
  return inject(Router).createUrlTree(['/login'], { queryParams: { returnUrl: state.url } });
};

/** Exige sesión y que el rol esté entre los permitidos; si no, lleva a "Acceso denegado". */
export const roleGuard =
  (...roles: Role[]): CanActivateFn =>
  (route, state) => {
    const auth = inject(AuthService);
    const router = inject(Router);
    const role = auth.role();
    if (!auth.authenticated() || role === null) {
      return router.createUrlTree(['/login'], { queryParams: { returnUrl: state.url } });
    }
    return roles.includes(role) ? true : router.createUrlTree(['/access-denied']);
  };

/** Rutas de inicio de sesión y registro: con sesión activa no tienen sentido. */
export const guestGuard: CanActivateFn = () =>
  inject(AuthService).authenticated() ? inject(Router).createUrlTree(['/catalog']) : true;
