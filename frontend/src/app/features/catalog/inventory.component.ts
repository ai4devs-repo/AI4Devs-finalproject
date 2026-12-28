import { ChangeDetectionStrategy, Component } from '@angular/core';

@Component({
  selector: 'app-inventory',
  template: `
    <section data-testid="page-inventory">
      <h2>Inventario</h2>
      <p>Próximamente.</p>
    </section>
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class InventoryComponent {}
