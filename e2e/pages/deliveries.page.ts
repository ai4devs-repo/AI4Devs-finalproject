import { type Locator, type Page, type Response } from '@playwright/test';

const isDeliveryList = (r: Response): boolean =>
  new URL(r.url()).pathname === '/api/loans' && r.request().method() === 'GET';

/** Entrega de equipos del ENCARGADO/ADMIN (HU-05b, PLAB-20), en /loans/deliveries. */
export class DeliveriesPage {
  readonly page: Locator;
  readonly title: Locator;
  readonly reload: Locator;
  readonly loading: Locator;
  readonly listError: Locator;
  readonly empty: Locator;
  readonly total: Locator;
  readonly table: Locator;
  readonly list: Locator;
  readonly pager: Locator;
  readonly previous: Locator;
  readonly next: Locator;
  readonly pageInfo: Locator;

  constructor(private readonly browserPage: Page) {
    this.page = browserPage.getByTestId('page-deliveries');
    this.title = this.page.getByRole('heading', { level: 1 });
    this.reload = browserPage.getByTestId('delivery-reload');
    this.loading = browserPage.getByTestId('delivery-loading');
    this.listError = browserPage.getByTestId('delivery-list-error');
    this.empty = browserPage.getByTestId('delivery-empty');
    this.total = browserPage.getByTestId('delivery-total');
    this.table = this.page.locator('table');
    this.list = browserPage.getByTestId('delivery-list');
    this.pager = browserPage.getByTestId('delivery-pager');
    this.previous = browserPage.getByTestId('delivery-prev');
    this.next = browserPage.getByTestId('delivery-next');
    this.pageInfo = browserPage.getByTestId('delivery-page-info');
  }

  navLink(): Locator {
    return this.browserPage.getByTestId('link-deliveries');
  }
  row(id: number): Locator {
    return this.browserPage.getByTestId(`delivery-row-${id}`);
  }
  requester(id: number): Locator {
    return this.browserPage.getByTestId(`delivery-requester-${id}`);
  }
  dates(id: number): Locator {
    return this.browserPage.getByTestId(`delivery-dates-${id}`);
  }
  item(id: number, equipmentId: number): Locator {
    return this.browserPage.getByTestId(`delivery-item-${id}-${equipmentId}`);
  }
  pickup(id: number): Locator {
    return this.browserPage.getByTestId(`delivery-pickup-${id}`);
  }
  status(id: number): Locator {
    return this.browserPage.getByTestId(`delivery-status-${id}`);
  }
  deliverButton(id: number): Locator {
    return this.browserPage.getByTestId(`delivery-deliver-${id}`);
  }
  prompt(id: number): Locator {
    return this.browserPage.getByTestId(`delivery-prompt-${id}`);
  }
  confirm(id: number): Locator {
    return this.browserPage.getByTestId(`delivery-confirm-${id}`);
  }
  cancel(id: number): Locator {
    return this.browserPage.getByTestId(`delivery-cancel-${id}`);
  }
  done(id: number): Locator {
    return this.browserPage.getByTestId(`delivery-done-${id}`);
  }
  deliveredAt(id: number): Locator {
    return this.browserPage.getByTestId(`delivery-delivered-at-${id}`);
  }
  effectiveEnd(id: number): Locator {
    return this.browserPage.getByTestId(`delivery-effective-end-${id}`);
  }
  error(id: number): Locator {
    return this.browserPage.getByTestId(`delivery-error-${id}`);
  }
  shortages(id: number): Locator {
    return this.browserPage.getByTestId(`delivery-shortages-${id}`);
  }
  refreshRow(id: number): Locator {
    return this.browserPage.getByTestId(`delivery-refresh-${id}`);
  }

  /** Abre "Entregas" por el menú (SPA) y espera la primera carga. */
  async open(): Promise<void> {
    const loaded = this.browserPage.waitForResponse(isDeliveryList);
    await this.navLink().click();
    await loaded;
    await this.page.waitFor({ state: 'visible' });
    await this.loading.waitFor({ state: 'detached' });
  }

  /** Recarga la lista (botón "Actualizar") y devuelve la respuesta de GET /api/loans. */
  async refresh(): Promise<Response> {
    const [response] = await Promise.all([this.browserPage.waitForResponse(isDeliveryList), this.reload.click()]);
    await this.loading.waitFor({ state: 'detached' });
    return response;
  }

  /** Pasa a la página siguiente del paginador y espera la lista. */
  async goNext(): Promise<void> {
    await Promise.all([this.browserPage.waitForResponse(isDeliveryList), this.next.click()]);
    await this.loading.waitFor({ state: 'detached' });
  }

  /** Recorre las páginas hasta que la fila del préstamo es visible (la lista trae todos los APROBADOS, no solo los de la prueba). */
  async reveal(id: number): Promise<Locator> {
    const row = this.row(id);
    for (let guard = 0; guard < 20; guard++) {
      if (await row.isVisible()) return row;
      if (!(await this.next.isEnabled())) break;
      await this.goNext();
    }
    await row.waitFor({ state: 'visible' });
    return row;
  }

  /** Entregar -> Confirmar entrega; devuelve la respuesta de POST /api/loans/{id}/delivery. */
  async deliver(id: number): Promise<Response> {
    await this.deliverButton(id).click();
    const [response] = await Promise.all([
      this.browserPage.waitForResponse((r) => r.url().endsWith(`/api/loans/${id}/delivery`) && r.request().method() === 'POST'),
      this.confirm(id).click(),
    ]);
    return response;
  }
}
