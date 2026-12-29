import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';

import { LOAN_STATUSES, LOAN_STATUS_LABELS, LoanStatus } from '../../models/loan-status';
import { BadgeComponent } from './badge.component';
import { EquipmentState } from './badge-presets';
import { EquipmentStateBadgeComponent } from './equipment-state-badge.component';
import { LoanStatusBadgeComponent } from './loan-status-badge.component';

@Component({
  imports: [BadgeComponent, LoanStatusBadgeComponent, EquipmentStateBadgeComponent],
  template: `
    <app-badge tone="success" icon="check">Hecho</app-badge>
    <app-loan-status-badge [status]="status()" data-testid="status" />
    <app-equipment-state-badge [state]="state()" data-testid="state">
      3 unidades disponibles
    </app-equipment-state-badge>
  `,
})
class HostComponent {
  readonly status = signal<LoanStatus>('SOLICITADO');
  readonly state = signal<EquipmentState>('available');
}

describe('badges', () => {
  const setup = () => {
    const fixture = TestBed.createComponent(HostComponent);
    fixture.detectChanges();
    return { fixture, host: fixture.componentInstance, root: fixture.nativeElement as HTMLElement };
  };

  it('el badge genérico proyecta el texto, aplica el tono y dibuja un icono decorativo', () => {
    const { root } = setup();
    const badge = root.querySelector('app-badge') as HTMLElement;
    expect(badge.classList.contains('badge-success')).toBe(true);
    expect(badge.textContent?.trim()).toBe('Hecho');
    expect(badge.querySelector('svg')?.getAttribute('aria-hidden')).toBe('true');
  });

  it('la etiqueta de préstamo muestra el texto actual y conserva los atributos del host', () => {
    const { fixture, host, root } = setup();
    const el = root.querySelector('[data-testid="status"]') as HTMLElement;
    for (const status of LOAN_STATUSES) {
      host.status.set(status);
      fixture.detectChanges();
      expect(el.textContent?.trim()).toBe(LOAN_STATUS_LABELS[status]);
      expect(el.querySelector('svg')).not.toBeNull();
    }
  });

  it('cada estado de préstamo pinta un icono distinto', () => {
    const { fixture, host, root } = setup();
    const el = root.querySelector('[data-testid="status"]') as HTMLElement;
    const drawn = LOAN_STATUSES.map((status) => {
      host.status.set(status);
      fixture.detectChanges();
      return Array.from(el.querySelectorAll('path'))
        .map((p) => p.getAttribute('d'))
        .join('|');
    });
    expect(new Set(drawn).size).toBe(LOAN_STATUSES.length);
  });

  it('la etiqueta de equipo proyecta el texto y cambia de tono con el estado', () => {
    const { fixture, host, root } = setup();
    const el = root.querySelector('[data-testid="state"]') as HTMLElement;
    expect(el.textContent?.trim()).toBe('3 unidades disponibles');
    expect(el.querySelector('app-badge')?.classList.contains('badge-success')).toBe(true);
    host.state.set('soldout');
    fixture.detectChanges();
    expect(el.querySelector('app-badge')?.classList.contains('badge-warning')).toBe(true);
  });
});
