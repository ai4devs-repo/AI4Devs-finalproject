import { ChangeDetectionStrategy, Component, input, output } from '@angular/core';

import { IconComponent } from '../icon/icon.component';

/** Paginador compartido. `page` es base 0, como `PageResponse.page`. */
@Component({
  selector: 'app-pager',
  imports: [IconComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './pager.component.scss',
  template: `
    <nav [attr.aria-label]="label()" [attr.data-testid]="testIdPrefix() + '-pager'">
      <button
        type="button"
        (click)="pageChange.emit(page() - 1)"
        [disabled]="page() <= 0"
        [attr.data-testid]="testIdPrefix() + '-prev'"
      >
        <app-icon name="chevron-left" size="sm" />
        Anterior
      </button>
      <span class="pager-info" [attr.data-testid]="testIdPrefix() + '-page-info'">
        Página {{ page() + 1 }} de {{ totalPages() }}
      </span>
      <button
        type="button"
        (click)="pageChange.emit(page() + 1)"
        [disabled]="page() + 1 >= totalPages()"
        [attr.data-testid]="testIdPrefix() + '-next'"
      >
        Siguiente
        <app-icon name="chevron-right" size="sm" />
      </button>
    </nav>
  `,
})
export class PagerComponent {
  readonly page = input.required<number>();
  readonly totalPages = input.required<number>();
  readonly label = input.required<string>();
  readonly testIdPrefix = input.required<string>();
  readonly pageChange = output<number>();
}
