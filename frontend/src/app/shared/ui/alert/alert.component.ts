import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';

import { IconName } from '../icon/icon-registry';
import { IconComponent } from '../icon/icon.component';

export type AlertTone = 'info' | 'success' | 'warning' | 'error';

const ALERT_ICONS: Record<AlertTone, IconName> = {
  info: 'info',
  success: 'check-circle',
  warning: 'alert-triangle',
  error: 'alert-circle',
};

/** `role` y `data-testid` los pone el consumidor en el host. */
@Component({
  selector: 'app-alert',
  imports: [IconComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './alert.component.scss',
  host: { '[class]': '"alert alert-" + tone()' },
  template: `<app-icon [name]="icon()" /><span class="alert-body"><ng-content /></span>`,
})
export class AlertComponent {
  readonly tone = input.required<AlertTone>();

  protected readonly icon = computed(() => ALERT_ICONS[this.tone()]);
}
