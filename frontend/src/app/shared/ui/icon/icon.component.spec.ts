import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';

import { ICONS, IconName } from './icon-registry';
import { IconComponent, IconSize } from './icon.component';

@Component({
  imports: [IconComponent],
  template: `<app-icon [name]="name()" [size]="size()" [label]="label()" />`,
})
class HostComponent {
  readonly name = signal<IconName>('clock');
  readonly size = signal<IconSize>('md');
  readonly label = signal<string | null>(null);
}

describe('IconComponent', () => {
  const setup = () => {
    const fixture = TestBed.createComponent(HostComponent);
    fixture.detectChanges();
    const root = fixture.nativeElement as HTMLElement;
    return { fixture, host: fixture.componentInstance, root };
  };

  it('dibuja un path por cada trazo del registro, sin innerHTML ni title', () => {
    const { root } = setup();
    const svg = root.querySelector('svg') as SVGElement;
    expect(svg.querySelectorAll('path').length).toBe(ICONS.clock.length);
    expect(svg.querySelector('title')).toBeNull();
    expect(svg.textContent?.trim()).toBe('');
    expect(svg.getAttribute('viewBox')).toBe('0 0 24 24');
  });

  it('es decorativo por defecto', () => {
    const { root } = setup();
    const svg = root.querySelector('svg') as SVGElement;
    expect(svg.getAttribute('aria-hidden')).toBe('true');
    expect(svg.getAttribute('role')).toBeNull();
    expect(svg.getAttribute('focusable')).toBe('false');
  });

  it('con label se expone como imagen', () => {
    const { fixture, host, root } = setup();
    host.label.set('Reloj');
    fixture.detectChanges();
    const svg = root.querySelector('svg') as SVGElement;
    expect(svg.getAttribute('aria-hidden')).toBeNull();
    expect(svg.getAttribute('role')).toBe('img');
    expect(svg.getAttribute('aria-label')).toBe('Reloj');
  });

  it('cambia el trazado y el tamaño con las entradas', () => {
    const { fixture, host, root } = setup();
    host.name.set('user');
    host.size.set('lg');
    fixture.detectChanges();
    expect(root.querySelectorAll('path').length).toBe(ICONS.user.length);
    expect(root.querySelector('app-icon')?.classList.contains('icon-lg')).toBe(true);
  });

  it('todos los iconos tienen al menos un trazo no vacío', () => {
    for (const paths of Object.values(ICONS) as readonly (readonly string[])[]) {
      expect(paths.length).toBeGreaterThan(0);
      paths.forEach((d) => expect(d.startsWith('M')).toBe(true));
    }
  });
});
