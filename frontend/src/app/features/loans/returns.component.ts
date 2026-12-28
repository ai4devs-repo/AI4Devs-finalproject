import { ChangeDetectionStrategy, Component } from '@angular/core';

@Component({
  selector: 'app-returns',
  template: `
    <section data-testid="page-returns">
      <h2>Devoluciones</h2>
      <p>Próximamente.</p>
    </section>
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ReturnsComponent {}
