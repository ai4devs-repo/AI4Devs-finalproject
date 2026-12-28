import { Routes } from '@angular/router';

import { guestGuard } from '../../core/auth/auth.guards';

export const AUTH_ROUTES: Routes = [
  {
    path: 'login',
    title: 'Iniciar sesión',
    canActivate: [guestGuard],
    loadComponent: () => import('./login.component').then((m) => m.LoginComponent),
  },
  {
    path: 'register',
    title: 'Crear cuenta',
    canActivate: [guestGuard],
    loadComponent: () => import('./register.component').then((m) => m.RegisterComponent),
  },
];
