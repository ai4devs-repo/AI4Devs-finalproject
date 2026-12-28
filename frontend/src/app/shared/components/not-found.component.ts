import { ChangeDetectionStrategy, Component } from '@angular/core';
import { RouterLink } from '@angular/router';

@Component({
  selector: 'app-not-found',
  imports: [RouterLink],
  template: `
    <section data-testid="page-not-found">
      <h2>Página no encontrada</h2>
      <p>La dirección que buscas no existe.</p>
      <a routerLink="/catalog" data-testid="not-found-home">Ir al catálogo</a>
    </section>
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class NotFoundComponent {}
