import { type Locator, type Page, type Response } from '@playwright/test';

const isInboxList = (r: Response): boolean => new URL(r.url()).pathname === '/api/loans' && r.request().method() === 'GET';

/** Bandeja de solicitudes del ENCARGADO/ADMIN (HU-05a), en /loans/inbox. */
export class InboxPage {
  readonly page: Locator;
  readonly status: Locator;
  readonly from: Locator;
  readonly to: Locator;
  readonly sort: Locator;
  readonly apply: Locator;
  readonly refresh: Locator;
  readonly rangeError: Locator;
  readonly loading: Locator;
  readonly error: Locator;
  readonly empty: Locator;
  readonly total: Locator;
  readonly list: Locator;
  readonly pager: Locator;
  readonly previous: Locator;
  readonly next: Locator;
  readonly pageInfo: Locator;

  constructor(private readonly browserPage: Page) {
    this.page = browserPage.getByTestId('page-inbox');
    this.status = browserPage.getByTestId('inbox-status');
    this.from = browserPage.getByTestId('inbox-from');
    this.to = browserPage.getByTestId('inbox-to');
    this.sort = browserPage.getByTestId('inbox-sort');
    this.apply = browserPage.getByTestId('inbox-apply');
    this.refresh = browserPage.getByTestId('inbox-refresh');
    this.rangeError = browserPage.getByTestId('inbox-range-error');
    this.loading = browserPage.getByTestId('inbox-loading');
    this.error = browserPage.getByTestId('inbox-error');
    this.empty = browserPage.getByTestId('inbox-empty');
    this.total = browserPage.getByTestId('inbox-total');
    this.list = browserPage.getByTestId('inbox-list');
    this.pager = browserPage.getByTestId('inbox-pager');
    this.previous = browserPage.getByTestId('inbox-prev');
    this.next = browserPage.getByTestId('inbox-next');
    this.pageInfo = browserPage.getByTestId('inbox-page-info');
  }

  card(id: number): Locator {
    return this.browserPage.getByTestId(`inbox-card-${id}`);
  }
  statusChip(id: number): Locator {
    return this.browserPage.getByTestId(`inbox-status-${id}`);
  }
  requester(id: number): Locator {
    return this.browserPage.getByTestId(`inbox-requester-${id}`);
  }
  approveButton(id: number): Locator {
    return this.browserPage.getByTestId(`inbox-approve-${id}`);
  }
  approveConfirm(id: number): Locator {
    return this.browserPage.getByTestId(`inbox-approve-confirm-${id}`);
  }
  approvePrompt(id: number): Locator {
    return this.browserPage.getByTestId(`inbox-approve-prompt-${id}`);
  }
  rejectButton(id: number): Locator {
    return this.browserPage.getByTestId(`inbox-reject-${id}`);
  }
  reasonInput(id: number): Locator {
    return this.browserPage.getByTestId(`inbox-reason-${id}`);
  }
  reasonError(id: number): Locator {
    return this.browserPage.getByTestId(`inbox-reason-error-${id}`);
  }
  rejectConfirm(id: number): Locator {
    return this.browserPage.getByTestId(`inbox-reject-confirm-${id}`);
  }
  approved(id: number): Locator {
    return this.browserPage.getByTestId(`inbox-approved-${id}`);
  }
  pickup(id: number): Locator {
    return this.browserPage.getByTestId(`inbox-pickup-${id}`);
  }
  approver(id: number): Locator {
    return this.browserPage.getByTestId(`inbox-approver-${id}`);
  }
  rejected(id: number): Locator {
    return this.browserPage.getByTestId(`inbox-rejected-${id}`);
  }
  cardError(id: number): Locator {
    return this.browserPage.getByTestId(`inbox-error-${id}`);
  }
  shortages(id: number): Locator {
    return this.browserPage.getByTestId(`inbox-shortages-${id}`);
  }
  cardRefresh(id: number): Locator {
    return this.browserPage.getByTestId(`inbox-refresh-${id}`);
  }
  reasonText(id: number): Locator {
    return this.browserPage.getByTestId(`inbox-reason-text-${id}`);
  }

  /** Abre la bandeja por el menú (SPA) y espera la primera carga. */
  async open(): Promise<void> {
    const loaded = this.browserPage.waitForResponse(isInboxList);
    await this.browserPage.getByTestId('nav-inbox').click();
    await loaded;
    await this.page.waitFor({ state: 'visible' });
    await this.loading.waitFor({ state: 'detached' });
  }

  /** Aplica un rango de fechas de inicio (y opcionalmente estado/orden) y devuelve la respuesta de GET /api/loans. */
  async filter(opts: { from?: string; to?: string; status?: string; sort?: string }): Promise<Response> {
    if (opts.status !== undefined) await this.status.selectOption(opts.status);
    if (opts.sort !== undefined) await this.sort.selectOption(opts.sort);
    if (opts.from !== undefined) await this.from.fill(opts.from);
    if (opts.to !== undefined) await this.to.fill(opts.to);
    const [response] = await Promise.all([this.browserPage.waitForResponse(isInboxList), this.apply.click()]);
    await this.loading.waitFor({ state: 'detached' });
    return response;
  }

  /** Aprobar -> Confirmar aprobación; devuelve la respuesta de POST /api/loans/{id}/approval. */
  async approve(id: number): Promise<Response> {
    await this.approveButton(id).click();
    const [response] = await Promise.all([
      this.browserPage.waitForResponse((r) => r.url().endsWith(`/api/loans/${id}/approval`) && r.request().method() === 'POST'),
      this.approveConfirm(id).click(),
    ]);
    return response;
  }

  /** Abre el formulario de rechazo, escribe el motivo y confirma; devuelve la respuesta de POST /rejection si se envió. */
  async reject(id: number, reason: string): Promise<Response> {
    await this.openReject(id, reason);
    const [response] = await Promise.all([
      this.browserPage.waitForResponse((r) => r.url().endsWith(`/api/loans/${id}/rejection`) && r.request().method() === 'POST'),
      this.rejectConfirm(id).click(),
    ]);
    return response;
  }

  async openReject(id: number, reason: string): Promise<void> {
    await this.rejectButton(id).click();
    await this.reasonInput(id).fill(reason);
  }
}
