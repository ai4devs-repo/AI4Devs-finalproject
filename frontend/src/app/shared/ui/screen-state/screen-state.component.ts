import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';

import { IconName } from '../icon/icon-registry';
import { IconComponent } from '../icon/icon.component';

export type ScreenStateKind = 'loading' | 'empty' | 'error' | 'success';

const STATE_ICONS: Record<Exclude<ScreenStateKind, 'loading'>, IconName> = {
  empty: 'search',
  error: 'alert-circle',
  success: 'check-circle',
};

/**
 * Estado de pantalla. El texto (y en `error` el botón "Reintentar") lo proyecta el consumidor,
 * que también conserva `role`, `aria-live` y `data-testid` en el host.
 */
@Component({
  selector: 'app-screen-state',
  imports: [IconComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './screen-state.component.scss',
  host: { '[class]': '"screen-state screen-state-" + kind()' },
  template: `
    @if (icon(); as name) {
      <app-icon [name]="name" size="lg" />
    } @else {
      <span class="spinner" aria-hidden="true"></span>
    }
    <div class="screen-state-body"><ng-content /></div>
  `,
})
export class ScreenStateComponent {
  readonly kind = input.required<ScreenStateKind>();

  protected readonly icon = computed<IconName | null>(() => {
    const kind = this.kind();
    return kind === 'loading' ? null : STATE_ICONS[kind];
  });
}
