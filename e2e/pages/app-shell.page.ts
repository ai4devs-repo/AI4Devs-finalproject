import { type Locator, type Page, type Response } from '@playwright/test';

/** Cabecera y navegación comunes a toda la aplicación (layout). */
export class AppShell {
  readonly userName: Locator;
  readonly userRole: Locator;
  readonly logoutButton: Locator;
  readonly accessDenied: Locator;
  readonly accessDeniedMessage: Locator;
  readonly bell: Locator;
  readonly bellCount: Locator;

  constructor(private readonly browserPage: Page) {
    this.userName = browserPage.getByTestId('user-name');
    this.userRole = browserPage.getByTestId('user-role');
    this.logoutButton = browserPage.getByTestId('logout-button');
    this.accessDenied = browserPage.getByTestId('page-access-denied');
    this.accessDeniedMessage = browserPage.getByTestId('access-denied-message');
    this.bell = browserPage.getByTestId('notifications-bell');
    this.bellCount = browserPage.getByTestId('notifications-unread-count');
  }

  nav(testId: 'nav-catalog' | 'nav-inventory' | 'nav-loans' | 'nav-inbox' | 'link-deliveries' | 'nav-returns' | 'nav-login' | 'nav-register'): Locator {
    return this.browserPage.getByTestId(testId);
  }

  /** Pulsa "Cerrar sesión" y devuelve la respuesta de POST /api/auth/logout. */
  async logout(): Promise<Response> {
    const [response] = await Promise.all([
      this.browserPage.waitForResponse(
        (r) => r.url().endsWith('/api/auth/logout') && r.request().method() === 'POST',
      ),
      this.logoutButton.click(),
    ]);
    return response;
  }
}
