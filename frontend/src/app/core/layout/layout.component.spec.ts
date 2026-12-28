import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';

import { LayoutComponent } from './layout.component';

describe('LayoutComponent', () => {
  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [LayoutComponent],
      providers: [provideRouter([])],
    }).compileComponents();
  });

  it('muestra el título, la navegación y el contenedor principal', async () => {
    const fixture = TestBed.createComponent(LayoutComponent);
    await fixture.whenStable();
    const root = fixture.nativeElement as HTMLElement;
    expect(root.querySelector('[data-testid="app-title"]')?.textContent).toContain('PrestaLab');
    expect(root.querySelector('[data-testid="main-nav"]')).not.toBeNull();
    expect(root.querySelector('[data-testid="main-content"]')).not.toBeNull();
  });

  it('enlaza cada opción de navegación a su ruta', async () => {
    const fixture = TestBed.createComponent(LayoutComponent);
    await fixture.whenStable();
    const root = fixture.nativeElement as HTMLElement;
    const hrefs = ['nav-catalog', 'nav-inventory', 'nav-loans', 'nav-login'].map((id) =>
      root.querySelector(`[data-testid="${id}"]`)?.getAttribute('href'),
    );
    expect(hrefs).toEqual(['/catalog', '/inventory', '/loans', '/login']);
  });
});
