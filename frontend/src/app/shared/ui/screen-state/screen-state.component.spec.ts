import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';

import { ScreenStateComponent, ScreenStateKind } from './screen-state.component';

@Component({
  imports: [ScreenStateComponent],
  template: `
    <app-screen-state [kind]="kind()" role="status" data-testid="estado">
      <p>Mensaje</p>
      <button type="button" data-testid="retry">Reintentar</button>
    </app-screen-state>
  `,
})
class HostComponent {
  readonly kind = signal<ScreenStateKind>('loading');
}

describe('ScreenStateComponent', () => {
  const setup = () => {
    const fixture = TestBed.createComponent(HostComponent);
    fixture.detectChanges();
    const el = (fixture.nativeElement as HTMLElement).querySelector(
      '[data-testid="estado"]',
    ) as HTMLElement;
    return { fixture, host: fixture.componentInstance, el };
  };

  it('en carga muestra un spinner oculto a lectores y no un icono', () => {
    const { el } = setup();
    const spinner = el.querySelector('.spinner');
    expect(spinner?.getAttribute('aria-hidden')).toBe('true');
    expect(el.querySelector('app-icon')).toBeNull();
  });

  it('en vacío, error y éxito muestra un icono decorativo distinto', () => {
    const { fixture, host, el } = setup();
    const drawn: string[] = [];
    for (const kind of ['empty', 'error', 'success'] as const) {
      host.kind.set(kind);
      fixture.detectChanges();
      expect(el.querySelector('.spinner')).toBeNull();
      expect(el.querySelector('svg')?.getAttribute('aria-hidden')).toBe('true');
      expect(el.classList.contains(`screen-state-${kind}`)).toBe(true);
      drawn.push(
        Array.from(el.querySelectorAll('path'))
          .map((p) => p.getAttribute('d'))
          .join('|'),
      );
    }
    expect(new Set(drawn).size).toBe(3);
  });

  it('proyecta el contenido y deja el role y el data-testid al consumidor', () => {
    const { el } = setup();
    expect(el.getAttribute('role')).toBe('status');
    expect(el.querySelector('[data-testid="retry"]')?.textContent?.trim()).toBe('Reintentar');
    expect(el.querySelector('p')?.textContent).toBe('Mensaje');
  });
});
