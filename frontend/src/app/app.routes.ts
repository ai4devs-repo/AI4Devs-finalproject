import { Routes } from '@angular/router';

import { authGuard, roleGuard } from './core/auth/auth.guards';

export const routes: Routes = [
  { path: '', pathMatch: 'full', redirectTo: 'catalog' },
  {
    path: '',
    loadChildren: () => import('./features/auth/auth.routes').then((m) => m.AUTH_ROUTES),
  },
  {
    path: 'catalog',
    canActivate: [authGuard],
    loadChildren: () => import('./features/catalog/catalog.routes').then((m) => m.CATALOG_ROUTES),
  },
  {
    path: 'inventory',
    canActivate: [roleGuard('ENCARGADO', 'ADMIN')],
    loadChildren: () => import('./features/catalog/catalog.routes').then((m) => m.INVENTORY_ROUTES),
  },
  {
    path: 'loans',
    canActivate: [authGuard],
    loadChildren: () => import('./features/loans/loans.routes').then((m) => m.LOANS_ROUTES),
  },
  {
    path: 'notifications',
    canActivate: [authGuard],
    loadChildren: () =>
      import('./features/notifications/notifications.routes').then((m) => m.NOTIFICATIONS_ROUTES),
  },
  {
    path: 'access-denied',
    title: 'Acceso denegado',
    loadComponent: () =>
      import('./shared/components/access-denied.component').then((m) => m.AccessDeniedComponent),
  },
  {
    path: '**',
    title: 'Página no encontrada',
    loadComponent: () =>
      import('./shared/components/not-found.component').then((m) => m.NotFoundComponent),
  },
];
