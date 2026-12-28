import { Routes } from '@angular/router';

export const CATALOG_ROUTES: Routes = [
  {
    path: '',
    title: 'Catálogo',
    loadComponent: () => import('./search.component').then((m) => m.CatalogSearchComponent),
  },
];

export const INVENTORY_ROUTES: Routes = [
  {
    path: '',
    title: 'Inventario',
    loadComponent: () => import('./inventory.component').then((m) => m.InventoryComponent),
  },
];
