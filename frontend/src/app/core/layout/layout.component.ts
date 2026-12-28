import { ChangeDetectionStrategy, Component, computed, inject } from '@angular/core';
import { Router, RouterLink, RouterLinkActive, RouterOutlet } from '@angular/router';

import { AuthService } from '../auth/auth.service';
import { Role } from '../../shared/models/role';

interface NavItem {
  label: string;
  path: string;
  testId: string;
  /** Roles que ven el enlace; `null` = cualquier usuario con sesión. */
  roles: Role[] | null;
}

const STAFF: Role[] = ['ENCARGADO', 'ADMIN'];

const AUTHENTICATED_ITEMS: NavItem[] = [
  { label: 'Catálogo', path: '/catalog', testId: 'nav-catalog', roles: null },
  { label: 'Inventario', path: '/inventory', testId: 'nav-inventory', roles: STAFF },
  { label: 'Mis préstamos', path: '/loans/mine', testId: 'nav-loans', roles: ['ESTUDIANTE'] },
  { label: 'Bandeja', path: '/loans/inbox', testId: 'nav-inbox', roles: STAFF },
  { label: 'Devoluciones', path: '/loans/returns', testId: 'nav-returns', roles: STAFF },
];

const ANONYMOUS_ITEMS: NavItem[] = [
  { label: 'Iniciar sesión', path: '/login', testId: 'nav-login', roles: null },
  { label: 'Crear cuenta', path: '/register', testId: 'nav-register', roles: null },
];

@Component({
  selector: 'app-layout',
  imports: [RouterOutlet, RouterLink, RouterLinkActive],
  templateUrl: './layout.component.html',
  styleUrl: './layout.component.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class LayoutComponent {
  private readonly auth = inject(AuthService);
  private readonly router = inject(Router);

  protected readonly title = 'PrestaLab';
  protected readonly user = this.auth.user;
  protected readonly navItems = computed<NavItem[]>(() => {
    const role = this.auth.role();
    if (!this.auth.authenticated() || role === null) {
      return ANONYMOUS_ITEMS;
    }
    return AUTHENTICATED_ITEMS.filter((item) => item.roles === null || item.roles.includes(role));
  });

  protected logout(): void {
    this.auth.logout().subscribe(() => {
      void this.router.navigate(['/login']);
    });
  }
}
