import { vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';

import { PagerComponent } from './pager.component';

describe('PagerComponent', () => {
  let fixture: ComponentFixture<PagerComponent>;
  const emitted = vi.fn<(page: number) => void>();

  const q = (id: string) =>
    (fixture.nativeElement as HTMLElement).querySelector(
      `[data-testid="inventory-${id}"]`,
    ) as HTMLElement;

  const setup = (page: number, totalPages: number) => {
    fixture = TestBed.createComponent(PagerComponent);
    fixture.componentRef.setInput('page', page);
    fixture.componentRef.setInput('totalPages', totalPages);
    fixture.componentRef.setInput('label', 'Paginación del inventario');
    fixture.componentRef.setInput('testIdPrefix', 'inventory');
    fixture.componentInstance.pageChange.subscribe(emitted);
    fixture.detectChanges();
  };

  beforeEach(() => emitted.mockClear());

  it('conserva los data-testid, el aria-label y los textos actuales', () => {
    setup(1, 4);
    expect(q('pager').tagName).toBe('NAV');
    expect(q('pager').getAttribute('aria-label')).toBe('Paginación del inventario');
    expect(q('prev').textContent?.trim()).toBe('Anterior');
    expect(q('next').textContent?.trim()).toBe('Siguiente');
    expect(q('page-info').textContent?.trim()).toBe('Página 2 de 4');
  });

  it('deshabilita Anterior en la primera página y Siguiente en la última', () => {
    setup(0, 1);
    expect((q('prev') as HTMLButtonElement).disabled).toBe(true);
    expect((q('next') as HTMLButtonElement).disabled).toBe(true);
    fixture.componentRef.setInput('totalPages', 3);
    fixture.componentRef.setInput('page', 2);
    fixture.detectChanges();
    expect((q('prev') as HTMLButtonElement).disabled).toBe(false);
    expect((q('next') as HTMLButtonElement).disabled).toBe(true);
  });

  it('emite la página anterior o siguiente (base 0)', () => {
    setup(1, 3);
    q('prev').click();
    q('next').click();
    expect(emitted).toHaveBeenNthCalledWith(1, 0);
    expect(emitted).toHaveBeenNthCalledWith(2, 2);
  });

  it('los iconos de los botones no aportan texto ni se anuncian', () => {
    setup(1, 3);
    q('prev').querySelectorAll('svg').forEach((svg) => {
      expect(svg.getAttribute('aria-hidden')).toBe('true');
      expect(svg.textContent?.trim()).toBe('');
    });
  });
});
