import { ChangeDetectionStrategy, Component } from '@angular/core';
import { RouterLink, RouterLinkActive, RouterOutlet } from '@angular/router';

interface NavItem {
  label: string;
  path: string;
  testId: string;
}

@Component({
  selector: 'app-layout',
  imports: [RouterOutlet, RouterLink, RouterLinkActive],
  templateUrl: './layout.component.html',
  styleUrl: './layout.component.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class LayoutComponent {
  protected readonly title = 'PrestaLab';
  protected readonly navItems: NavItem[] = [
    { label: 'Catálogo', path: '/catalog', testId: 'nav-catalog' },
    { label: 'Inventario', path: '/inventory', testId: 'nav-inventory' },
    { label: 'Préstamos', path: '/loans', testId: 'nav-loans' },
    { label: 'Iniciar sesión', path: '/login', testId: 'nav-login' },
  ];
}
