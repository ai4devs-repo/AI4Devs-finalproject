import { Routes } from '@angular/router';

export const LOANS_ROUTES: Routes = [
  { path: '', pathMatch: 'full', redirectTo: 'mine' },
  {
    path: 'new',
    title: 'Solicitar préstamo',
    loadComponent: () => import('./loan-request.component').then((m) => m.LoanRequestComponent),
  },
  {
    path: 'mine',
    title: 'Mis solicitudes',
    loadComponent: () => import('./my-requests.component').then((m) => m.MyRequestsComponent),
  },
  {
    path: 'inbox',
    title: 'Bandeja de solicitudes',
    loadComponent: () => import('./inbox.component').then((m) => m.InboxComponent),
  },
  {
    path: 'returns',
    title: 'Devoluciones',
    loadComponent: () => import('./returns.component').then((m) => m.ReturnsComponent),
  },
];
