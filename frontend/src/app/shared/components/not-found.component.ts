import { ChangeDetectionStrategy, Component } from '@angular/core';
import { RouterLink } from '@angular/router';

@Component({
  selector: 'app-not-found',
  imports: [RouterLink],
  template: `
    <section class="stack" data-testid="page-not-found">
      <h1>Página no encontrada</h1>
      <p>La dirección que buscas no existe.</p>
      <div class="cluster">
        <a class="btn btn-primary" routerLink="/catalog" data-testid="not-found-home"
          >Ir al catálogo</a
        >
      </div>
    </section>
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class NotFoundComponent {}
