import { Routes } from '@angular/router';

export const routes: Routes = [
  { path: '', pathMatch: 'full', redirectTo: 'catalog' },
  {
    path: '',
    loadChildren: () => import('./features/auth/auth.routes').then((m) => m.AUTH_ROUTES),
  },
  {
    path: 'catalog',
    loadChildren: () => import('./features/catalog/catalog.routes').then((m) => m.CATALOG_ROUTES),
  },
  {
    path: 'inventory',
    loadChildren: () => import('./features/catalog/catalog.routes').then((m) => m.INVENTORY_ROUTES),
  },
  {
    path: 'loans',
    loadChildren: () => import('./features/loans/loans.routes').then((m) => m.LOANS_ROUTES),
  },
  {
    path: '**',
    title: 'Página no encontrada',
    loadComponent: () =>
      import('./shared/components/not-found.component').then((m) => m.NotFoundComponent),
  },
];
