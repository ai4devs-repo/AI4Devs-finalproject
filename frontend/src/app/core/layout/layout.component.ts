import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  computed,
  inject,
  signal,
  viewChild,
} from '@angular/core';
import { Router, RouterLink, RouterLinkActive, RouterOutlet } from '@angular/router';

import { AuthService } from '../auth/auth.service';
import { UnreadCountService } from '../notifications/unread-count.service';
import { Role } from '../../shared/models/role';
import { IconComponent } from '../../shared/ui/icon/icon.component';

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
  { label: 'Entregas', path: '/loans/deliveries', testId: 'link-deliveries', roles: STAFF },
  { label: 'Devoluciones', path: '/loans/returns', testId: 'nav-returns', roles: STAFF },
];

const ANONYMOUS_ITEMS: NavItem[] = [
  { label: 'Iniciar sesión', path: '/login', testId: 'nav-login', roles: null },
  { label: 'Crear cuenta', path: '/register', testId: 'nav-register', roles: null },
];

@Component({
  selector: 'app-layout',
  imports: [RouterOutlet, RouterLink, RouterLinkActive, IconComponent],
  templateUrl: './layout.component.html',
  styleUrl: './layout.component.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class LayoutComponent {
  private readonly auth = inject(AuthService);
  private readonly router = inject(Router);
  private readonly unread = inject(UnreadCountService);

  protected readonly title = 'PrestaLab';
  protected readonly user = this.auth.user;
  protected readonly unreadCount = this.unread.count;
  protected readonly unreadBadge = computed(() =>
    this.unread.count() > 99 ? '99+' : String(this.unread.count()),
  );
  protected readonly bellLabel = computed(() => {
    const count = this.unread.count();
    return count === 0 ? 'Alertas, sin alertas nuevas' : `Alertas, ${count} sin leer`;
  });
  protected readonly navItems = computed<NavItem[]>(() => {
    const role = this.auth.role();
    if (!this.auth.authenticated() || role === null) {
      return ANONYMOUS_ITEMS;
    }
    return AUTHENTICATED_ITEMS.filter((item) => item.roles === null || item.roles.includes(role));
  });

  /** Estado de presentación del menú compacto (<768 px); la navegación se pinta siempre una sola vez. */
  protected readonly menuOpen = signal(false);
  private readonly mainContent = viewChild<ElementRef<HTMLElement>>('mainContent');
  private readonly menuToggleButton = viewChild<ElementRef<HTMLButtonElement>>('menuToggle');

  protected toggleMenu(): void {
    this.menuOpen.update((open) => !open);
  }

  protected closeMenu(restoreFocus: boolean): void {
    if (!this.menuOpen()) {
      return;
    }
    this.menuOpen.set(false);
    if (restoreFocus) {
      this.menuToggleButton()?.nativeElement.focus();
    }
  }

  protected skipToContent(event: Event): void {
    event.preventDefault();
    this.mainContent()?.nativeElement.focus();
  }

  protected logout(): void {
    this.closeMenu(false);
    this.auth.logout().subscribe(() => {
      void this.router.navigate(['/login']);
    });
  }
}
