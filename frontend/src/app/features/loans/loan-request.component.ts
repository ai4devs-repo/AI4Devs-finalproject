import { ChangeDetectionStrategy, Component } from '@angular/core';

@Component({
  selector: 'app-loan-request',
  template: `
    <section data-testid="page-loan-request">
      <h2>Solicitar préstamo</h2>
      <p>Próximamente.</p>
    </section>
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class LoanRequestComponent {}
