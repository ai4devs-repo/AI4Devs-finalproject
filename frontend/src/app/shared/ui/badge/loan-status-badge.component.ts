import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';

import { LOAN_STATUS_LABELS, LoanStatus } from '../../models/loan-status';
import { BadgeComponent } from './badge.component';
import { LOAN_STATUS_BADGES } from './badge-presets';

/** El consumidor pone `data-testid` y `data-status` en el host. */
@Component({
  selector: 'app-loan-status-badge',
  imports: [BadgeComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { style: 'display: inline-flex' },
  template: `<app-badge [tone]="preset().tone" [icon]="preset().icon">{{ label() }}</app-badge>`,
})
export class LoanStatusBadgeComponent {
  readonly status = input.required<LoanStatus>();

  protected readonly preset = computed(() => LOAN_STATUS_BADGES[this.status()]);
  protected readonly label = computed(() => LOAN_STATUS_LABELS[this.status()]);
}
