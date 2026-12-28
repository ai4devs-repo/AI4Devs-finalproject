import { ChangeDetectionStrategy, Component } from '@angular/core';

@Component({
  selector: 'app-my-requests',
  template: `
    <section data-testid="page-my-requests">
      <h2>Mis solicitudes</h2>
      <p>Próximamente.</p>
    </section>
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class MyRequestsComponent {}
