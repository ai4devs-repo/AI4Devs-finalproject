import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';

import { BadgeComponent } from './badge.component';
import { EQUIPMENT_STATE_BADGES, EquipmentState } from './badge-presets';

/** El texto se proyecta (varía según el contexto); el consumidor pone `data-testid` y `data-state`. */
@Component({
  selector: 'app-equipment-state-badge',
  imports: [BadgeComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { style: 'display: inline-flex' },
  template: `<app-badge [tone]="preset().tone" [icon]="preset().icon"><ng-content /></app-badge>`,
})
export class EquipmentStateBadgeComponent {
  readonly state = input.required<EquipmentState>();

  protected readonly preset = computed(() => EQUIPMENT_STATE_BADGES[this.state()]);
}
