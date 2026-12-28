import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';

import { AlertComponent, AlertTone } from './alert.component';

@Component({
  imports: [AlertComponent],
  template: `<app-alert [tone]="tone()" role="alert" data-testid="aviso">Algo pasó</app-alert>`,
})
class HostComponent {
  readonly tone = signal<AlertTone>('error');
}

describe('AlertComponent', () => {
  const setup = () => {
    const fixture = TestBed.createComponent(HostComponent);
    fixture.detectChanges();
    const el = (fixture.nativeElement as HTMLElement).querySelector(
      '[data-testid="aviso"]',
    ) as HTMLElement;
    return { fixture, host: fixture.componentInstance, el };
  };

  it('proyecta el texto sin añadir texto propio y conserva role y data-testid del consumidor', () => {
    const { el } = setup();
    expect(el.textContent?.trim()).toBe('Algo pasó');
    expect(el.getAttribute('role')).toBe('alert');
  });

  it('no pone role propio cuando el consumidor no lo declara', () => {
    const fixture = TestBed.createComponent(AlertComponent);
    fixture.componentRef.setInput('tone', 'info');
    fixture.detectChanges();
    expect((fixture.nativeElement as HTMLElement).getAttribute('role')).toBeNull();
  });

  it('el icono es decorativo y cambia con el tono', () => {
    const { fixture, host, el } = setup();
    const drawn: string[] = [];
    for (const tone of ['info', 'success', 'warning', 'error'] as const) {
      host.tone.set(tone);
      fixture.detectChanges();
      expect(el.classList.contains(`alert-${tone}`)).toBe(true);
      expect(el.querySelector('svg')?.getAttribute('aria-hidden')).toBe('true');
      drawn.push(
        Array.from(el.querySelectorAll('path'))
          .map((p) => p.getAttribute('d'))
          .join('|'),
      );
    }
    expect(new Set(drawn).size).toBe(4);
  });
});
