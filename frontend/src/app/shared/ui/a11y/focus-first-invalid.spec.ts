import { Component, Injector, inject } from '@angular/core';
import { TestBed } from '@angular/core/testing';

import { focusFirstInvalid } from './focus-first-invalid';

@Component({
  template: `
    <form>
      <input id="ok" aria-invalid="false" />
      <input id="first" aria-invalid="true" />
      <input id="second" aria-invalid="true" />
    </form>
  `,
})
class HostComponent {
  readonly injector = inject(Injector);
}

@Component({ template: `<input id="ok" />` })
class CleanComponent {
  readonly injector = inject(Injector);
}

describe('focusFirstInvalid', () => {
  it('enfoca el primer control con aria-invalid="true"', async () => {
    const fixture = TestBed.createComponent(HostComponent);
    fixture.detectChanges();
    const host = fixture.nativeElement as HTMLElement;
    document.body.appendChild(host);
    focusFirstInvalid(host, fixture.componentInstance.injector);
    await fixture.whenStable();
    fixture.detectChanges();
    expect(document.activeElement?.id).toBe('first');
    host.remove();
  });

  it('no falla si no hay controles inválidos', async () => {
    const fixture = TestBed.createComponent(CleanComponent);
    fixture.detectChanges();
    const host = fixture.nativeElement as HTMLElement;
    expect(() => focusFirstInvalid(host, fixture.componentInstance.injector)).not.toThrow();
    await fixture.whenStable();
    expect(document.activeElement?.id).not.toBe('ok');
  });
});
