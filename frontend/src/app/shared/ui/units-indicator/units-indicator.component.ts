import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';

export const MAX_DOTS = 5;

/**
 * Un punto por unidad disponible hasta 5 y "+" si hay más. Los puntos son decorativos
 * (`aria-hidden`); el texto solo se pinta con `showText` (por defecto lo aporta la etiqueta
 * de disponibilidad hermana). Sin animación.
 */
@Component({
  selector: 'app-units-indicator',
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './units-indicator.component.scss',
  template: `
    <span class="dots" aria-hidden="true">
      @for (dot of dots(); track $index) {
        <span class="dot"></span>
      }
      @if (overflow()) {
        <span class="more">+</span>
      }
    </span>
    @if (showText() && text(); as value) {
      <span class="text">{{ value }}</span>
    }
  `,
})
export class UnitsIndicatorComponent {
  readonly units = input.required<number>();
  readonly showText = input(false);

  protected readonly dots = computed(() =>
    Array.from({ length: Math.max(0, Math.min(this.units(), MAX_DOTS)) }),
  );
  protected readonly overflow = computed(() => this.units() > MAX_DOTS);
  protected readonly text = computed(() => {
    const units = this.units();
    if (units < 1) {
      return '';
    }
    return units === 1 ? '1 unidad disponible' : `${units} unidades disponibles`;
  });
}
