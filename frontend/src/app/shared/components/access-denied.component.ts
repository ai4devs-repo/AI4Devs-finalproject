import { ChangeDetectionStrategy, Component } from '@angular/core';
import { RouterLink } from '@angular/router';

@Component({
  selector: 'app-access-denied',
  imports: [RouterLink],
  template: `
    <section data-testid="page-access-denied">
      <h2>Acceso denegado</h2>
      <p role="alert" data-testid="access-denied-message">Acceso denegado</p>
      <a routerLink="/catalog" data-testid="access-denied-home">Ir al catálogo</a>
    </section>
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AccessDeniedComponent {}
