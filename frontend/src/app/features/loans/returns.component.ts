import { ChangeDetectionStrategy, Component } from '@angular/core';

@Component({
  selector: 'app-returns',
  template: `
    <section data-testid="page-returns">
      <h1>Devoluciones</h1>
      <p>Próximamente.</p>
    </section>
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ReturnsComponent {}
