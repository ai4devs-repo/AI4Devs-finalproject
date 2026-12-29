import { ChangeDetectionStrategy, Component, input } from '@angular/core';

import { IconComponent } from '../icon/icon.component';
import { IconName } from '../icon/icon-registry';
import { BadgeTone } from './badge-presets';

@Component({
  selector: 'app-badge',
  imports: [IconComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './badge.component.scss',
  host: { '[class]': '"badge badge-" + tone()' },
  template: `<app-icon [name]="icon()" size="sm" /><span><ng-content /></span>`,
})
export class BadgeComponent {
  readonly tone = input.required<BadgeTone>();
  readonly icon = input.required<IconName>();
}
