import { TestBed } from '@angular/core/testing';

import { UnitsIndicatorComponent } from './units-indicator.component';

describe('UnitsIndicatorComponent', () => {
  const render = (units: number, showText = false) => {
    const fixture = TestBed.createComponent(UnitsIndicatorComponent);
    fixture.componentRef.setInput('units', units);
    fixture.componentRef.setInput('showText', showText);
    fixture.detectChanges();
    const root = fixture.nativeElement as HTMLElement;
    return {
      dots: root.querySelectorAll('.dot').length,
      more: root.querySelector('.more'),
      text: root.querySelector('.text')?.textContent?.trim() ?? null,
      hidden: root.querySelector('.dots')?.getAttribute('aria-hidden'),
    };
  };

  it('pinta un punto por unidad hasta 5, sin "+"', () => {
    expect(render(3)).toMatchObject({ dots: 3, more: null, hidden: 'true' });
    expect(render(5)).toMatchObject({ dots: 5, more: null });
  });

  it('con más de 5 unidades pinta 5 puntos y "+"', () => {
    const result = render(9);
    expect(result.dots).toBe(5);
    expect(result.more?.textContent).toBe('+');
  });

  it('sin unidades no pinta puntos ni texto', () => {
    expect(render(0, true)).toMatchObject({ dots: 0, more: null, text: null });
  });

  it('por defecto no repite el texto de disponibilidad', () => {
    expect(render(3).text).toBeNull();
  });

  it('con showText usa singular y plural', () => {
    expect(render(1, true).text).toBe('1 unidad disponible');
    expect(render(4, true).text).toBe('4 unidades disponibles');
  });
});
