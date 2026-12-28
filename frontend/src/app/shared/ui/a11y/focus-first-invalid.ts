import { Injector, afterNextRender } from '@angular/core';

/**
 * Enfoca el primer control con `aria-invalid="true"` dentro de `host`, una vez Angular
 * ha pintado los errores. Se pasa el `Injector` del componente (`inject(Injector)`)
 * porque normalmente se llama desde un manejador de eventos, fuera del contexto de inyección.
 */
export function focusFirstInvalid(host: HTMLElement, injector: Injector): void {
  afterNextRender(
    () => {
      host.querySelector<HTMLElement>('[aria-invalid="true"]')?.focus();
    },
    { injector },
  );
}
