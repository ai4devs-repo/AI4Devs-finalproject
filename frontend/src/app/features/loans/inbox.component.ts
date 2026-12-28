import { ChangeDetectionStrategy, Component } from '@angular/core';

@Component({
  selector: 'app-inbox',
  template: `
    <section data-testid="page-inbox">
      <h2>Bandeja de solicitudes</h2>
      <p>Próximamente.</p>
    </section>
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class InboxComponent {}
