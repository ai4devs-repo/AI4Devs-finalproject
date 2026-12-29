import { type Locator, type Page, type Response } from '@playwright/test';

const isNotificationList = (r: Response): boolean =>
  new URL(r.url()).pathname === '/api/notifications' && r.request().method() === 'GET';

/** Bandeja de alertas (PLAB-16), en /notifications; se abre con la campana del encabezado. */
export class NotificationsPage {
  readonly page: Locator;
  readonly unreadOnly: Locator;
  readonly list: Locator;
  readonly empty: Locator;
  readonly error: Locator;
  readonly loading: Locator;
  readonly bell: Locator;
  readonly bellCount: Locator;

  constructor(private readonly browserPage: Page) {
    this.page = browserPage.getByTestId('page-notifications');
    this.unreadOnly = browserPage.getByTestId('notifications-unread-only');
    this.list = browserPage.getByTestId('notifications-list');
    this.empty = browserPage.getByTestId('notifications-empty');
    this.error = browserPage.getByTestId('notifications-error');
    this.loading = browserPage.getByTestId('notifications-loading');
    this.bell = browserPage.getByTestId('notifications-bell');
    this.bellCount = browserPage.getByTestId('notifications-unread-count');
  }

  item(id: number): Locator {
    return this.browserPage.getByTestId(`notification-item-${id}`);
  }

  readButton(id: number): Locator {
    return this.browserPage.getByTestId(`notification-read-${id}`);
  }

  /** Alerta del préstamo (el encabezado dice "Solicitud #<id> de ..."), sin conocer el id de la alerta. */
  itemOfLoan(loanId: number): Locator {
    return this.browserPage
      .getByTestId(/^notification-item-\d+$/)
      .filter({ hasText: new RegExp(`Solicitud #${loanId}\\b`) });
  }

  /** Abre la bandeja con la campana y espera la primera carga. */
  async open(): Promise<Response> {
    const [response] = await Promise.all([
      this.browserPage.waitForResponse(isNotificationList),
      this.bell.click(),
    ]);
    await this.page.waitFor({ state: 'visible' });
    await this.loading.waitFor({ state: 'detached' });
    return response;
  }

  /** Marca la alerta como leída y devuelve la respuesta de POST /api/notifications/{id}/read. */
  async markAsRead(id: number): Promise<Response> {
    const [response] = await Promise.all([
      this.browserPage.waitForResponse(
        (r) => r.url().endsWith(`/api/notifications/${id}/read`) && r.request().method() === 'POST',
      ),
      this.readButton(id).click(),
    ]);
    return response;
  }

  /** Activa o desactiva "solo no leídas" y espera la recarga. */
  async setUnreadOnly(checked: boolean): Promise<void> {
    await Promise.all([this.browserPage.waitForResponse(isNotificationList), this.unreadOnly.setChecked(checked)]);
    await this.loading.waitFor({ state: 'detached' });
  }
}
