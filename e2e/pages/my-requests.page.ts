import { type Locator, type Page, type Response } from '@playwright/test';

/** "Mis solicitudes" del estudiante (HU-04), en /loans/mine. */
export class MyRequestsPage {
  readonly page: Locator;
  readonly created: Locator;
  readonly status: Locator;
  readonly list: Locator;
  readonly empty: Locator;
  readonly loading: Locator;
  readonly error: Locator;

  constructor(private readonly browserPage: Page) {
    this.page = browserPage.getByTestId('page-my-requests');
    this.created = browserPage.getByTestId('my-requests-created');
    this.status = browserPage.getByTestId('my-requests-status');
    this.list = browserPage.getByTestId('my-requests-list');
    this.empty = browserPage.getByTestId('my-requests-empty');
    this.loading = browserPage.getByTestId('my-requests-loading');
    this.error = browserPage.getByTestId('my-requests-error');
  }

  card(id: number): Locator {
    return this.browserPage.getByTestId(`loan-card-${id}`);
  }

  statusChip(id: number): Locator {
    return this.browserPage.getByTestId(`loan-status-${id}`);
  }

  reason(id: number): Locator {
    return this.browserPage.getByTestId(`loan-reason-${id}`);
  }

  /** Abre "Mis préstamos" por el menú (SPA) y espera la primera carga. */
  async open(): Promise<void> {
    await this.browserPage.getByTestId('nav-loans').click();
    await this.page.waitFor({ state: 'visible' });
    await this.loading.waitFor({ state: 'detached' });
  }

  /** Filtra por estado y devuelve la respuesta de GET /api/loans/mine que provoca. */
  async filterBy(status: string): Promise<Response> {
    const [response] = await Promise.all([
      this.browserPage.waitForResponse(
        (r) => new URL(r.url()).pathname === '/api/loans/mine' && r.request().method() === 'GET',
      ),
      this.status.selectOption(status),
    ]);
    await this.loading.waitFor({ state: 'detached' });
    return response;
  }
}
