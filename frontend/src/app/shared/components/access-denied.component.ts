import { ChangeDetectionStrategy, Component } from '@angular/core';
import { RouterLink } from '@angular/router';

import { AlertComponent } from '../ui/alert/alert.component';

@Component({
  selector: 'app-access-denied',
  imports: [RouterLink, AlertComponent],
  template: `
    <section class="stack" data-testid="page-access-denied">
      <h1>Acceso denegado</h1>
      <app-alert tone="error" role="alert" data-testid="access-denied-message"
        >Acceso denegado</app-alert
      >
      <p data-testid="access-denied-detail">No tienes permiso para ver esta página.</p>
      <div class="cluster">
        <a class="btn btn-primary" routerLink="/catalog" data-testid="access-denied-home"
          >Ir al catálogo</a
        >
      </div>
    </section>
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AccessDeniedComponent {}
