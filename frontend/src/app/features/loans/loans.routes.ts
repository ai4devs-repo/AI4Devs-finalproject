import { inject } from '@angular/core';
import { Routes } from '@angular/router';

import { roleGuard } from '../../core/auth/auth.guards';
import { AuthService } from '../../core/auth/auth.service';

export const LOANS_ROUTES: Routes = [
  {
    path: '',
    pathMatch: 'full',
    redirectTo: () => (inject(AuthService).role() === 'ESTUDIANTE' ? 'mine' : 'inbox'),
  },
  {
    path: 'new',
    canActivate: [roleGuard('ESTUDIANTE')],
    title: 'Solicitar préstamo',
    loadComponent: () => import('./loan-request.component').then((m) => m.LoanRequestComponent),
  },
  {
    path: 'mine',
    canActivate: [roleGuard('ESTUDIANTE')],
    title: 'Mis solicitudes',
    loadComponent: () => import('./my-requests.component').then((m) => m.MyRequestsComponent),
  },
  {
    path: 'inbox',
    canActivate: [roleGuard('ENCARGADO', 'ADMIN')],
    title: 'Bandeja de solicitudes',
    loadComponent: () => import('./inbox.component').then((m) => m.InboxComponent),
  },
  {
    path: 'deliveries',
    canActivate: [roleGuard('ENCARGADO', 'ADMIN')],
    title: 'Entregas',
    loadComponent: () => import('./deliveries.component').then((m) => m.DeliveriesComponent),
  },
  {
    path: 'returns',
    canActivate: [roleGuard('ENCARGADO', 'ADMIN')],
    title: 'Devoluciones',
    loadComponent: () => import('./returns.component').then((m) => m.ReturnsComponent),
  },
];
