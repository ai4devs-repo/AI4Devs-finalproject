import { type Locator, type Page, type Response } from '@playwright/test';

const isReturnList = (r: Response): boolean =>
  new URL(r.url()).pathname === '/api/loans' && r.request().method() === 'GET';

/** Devolución de equipos del ENCARGADO/ADMIN (HU-05c, PLAB-21), en /loans/returns. */
export class ReturnsPage {
  readonly page: Locator;
  readonly title: Locator;
  readonly statusFilter: Locator;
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
    this.page = browserPage.getByTestId('page-returns');
    this.title = this.page.getByRole('heading', { level: 1 });
    this.statusFilter = browserPage.getByTestId('return-status-filter');
    this.reload = browserPage.getByTestId('return-reload');
    this.loading = browserPage.getByTestId('return-loading');
    this.listError = browserPage.getByTestId('return-list-error');
    this.empty = browserPage.getByTestId('return-empty');
    this.total = browserPage.getByTestId('return-total');
    this.table = this.page.locator('table');
    this.list = browserPage.getByTestId('return-list');
    this.pager = browserPage.getByTestId('return-pager');
    this.previous = browserPage.getByTestId('return-prev');
    this.next = browserPage.getByTestId('return-next');
    this.pageInfo = browserPage.getByTestId('return-page-info');
  }

  navLink(): Locator {
    return this.browserPage.getByTestId('nav-returns');
  }
  row(id: number): Locator {
    return this.browserPage.getByTestId(`return-row-${id}`);
  }
  requester(id: number): Locator {
    return this.browserPage.getByTestId(`return-requester-${id}`);
  }
  item(id: number, equipmentId: number): Locator {
    return this.browserPage.getByTestId(`return-item-${id}-${equipmentId}`);
  }
  endDate(id: number): Locator {
    return this.browserPage.getByTestId(`return-end-date-${id}`);
  }
  status(id: number): Locator {
    return this.browserPage.getByTestId(`return-status-${id}`);
  }
  start(id: number): Locator {
    return this.browserPage.getByTestId(`return-start-${id}`);
  }
  form(id: number): Locator {
    return this.browserPage.getByTestId(`return-form-${id}`);
  }
  fieldset(id: number, equipmentId: number): Locator {
    return this.browserPage.getByTestId(`return-fieldset-${id}-${equipmentId}`);
  }
  good(id: number, equipmentId: number): Locator {
    return this.browserPage.getByTestId(`return-good-${id}-${equipmentId}`);
  }
  defective(id: number, equipmentId: number): Locator {
    return this.browserPage.getByTestId(`return-defective-${id}-${equipmentId}`);
  }
  notes(id: number, equipmentId: number): Locator {
    return this.browserPage.getByTestId(`return-notes-${id}-${equipmentId}`);
  }
  damaged(id: number, equipmentId: number): Locator {
    return this.browserPage.getByTestId(`return-damaged-${id}-${equipmentId}`);
  }
  lost(id: number, equipmentId: number): Locator {
    return this.browserPage.getByTestId(`return-lost-${id}-${equipmentId}`);
  }
  notesDamaged(id: number, equipmentId: number): Locator {
    return this.browserPage.getByTestId(`return-notes-damaged-${id}-${equipmentId}`);
  }
  notesLost(id: number, equipmentId: number): Locator {
    return this.browserPage.getByTestId(`return-notes-lost-${id}-${equipmentId}`);
  }
  notesDamagedError(id: number, equipmentId: number): Locator {
    return this.browserPage.getByTestId(`return-notes-damaged-error-${id}-${equipmentId}`);
  }
  notesLostError(id: number, equipmentId: number): Locator {
    return this.browserPage.getByTestId(`return-notes-lost-error-${id}-${equipmentId}`);
  }
  inventoryWarning(id: number): Locator {
    return this.browserPage.getByTestId(`return-inventory-warning-${id}`);
  }
  affected(id: number): Locator {
    return this.browserPage.getByTestId(`return-affected-${id}`);
  }
  affectedLoan(affectedLoanId: number): Locator {
    return this.browserPage.getByTestId(`return-affected-loan-${affectedLoanId}`);
  }
  notesError(id: number, equipmentId: number): Locator {
    return this.browserPage.getByTestId(`return-notes-error-${id}-${equipmentId}`);
  }
  sumError(id: number, equipmentId: number): Locator {
    return this.browserPage.getByTestId(`return-sum-error-${id}-${equipmentId}`);
  }
  review(id: number): Locator {
    return this.browserPage.getByTestId(`return-review-${id}`);
  }
  cancel(id: number): Locator {
    return this.browserPage.getByTestId(`return-cancel-${id}`);
  }
  prompt(id: number): Locator {
    return this.browserPage.getByTestId(`return-prompt-${id}`);
  }
  summary(id: number): Locator {
    return this.browserPage.getByTestId(`return-summary-${id}`);
  }
  confirm(id: number): Locator {
    return this.browserPage.getByTestId(`return-confirm-${id}`);
  }
  back(id: number): Locator {
    return this.browserPage.getByTestId(`return-back-${id}`);
  }
  done(id: number): Locator {
    return this.browserPage.getByTestId(`return-done-${id}`);
  }
  returnedAt(id: number): Locator {
    return this.browserPage.getByTestId(`return-returned-at-${id}`);
  }
  error(id: number): Locator {
    return this.browserPage.getByTestId(`return-error-${id}`);
  }
  errorDetails(id: number): Locator {
    return this.browserPage.getByTestId(`return-error-details-${id}`);
  }
  refreshRow(id: number): Locator {
    return this.browserPage.getByTestId(`return-refresh-${id}`);
  }

  /** Abre "Devoluciones" por el menú (SPA) y espera la primera carga. */
  async open(): Promise<void> {
    const loaded = this.browserPage.waitForResponse(isReturnList);
    await this.navLink().click();
    await loaded;
    await this.page.waitFor({ state: 'visible' });
    await this.loading.waitFor({ state: 'detached' });
  }

  /** Recarga la lista (botón "Actualizar"). */
  async refresh(): Promise<Response> {
    const [response] = await Promise.all([
      this.browserPage.waitForResponse(isReturnList),
      this.reload.click(),
    ]);
    await this.loading.waitFor({ state: 'detached' });
    return response;
  }

  /** Cambia el filtro de estado (ENTREGADO o VENCIDO) y espera la lista. */
  async filterBy(status: 'ENTREGADO' | 'VENCIDO'): Promise<Response> {
    const [response] = await Promise.all([
      this.browserPage.waitForResponse(isReturnList),
      this.statusFilter.selectOption(status),
    ]);
    await this.loading.waitFor({ state: 'detached' });
    return response;
  }

  async goNext(): Promise<void> {
    await Promise.all([this.browserPage.waitForResponse(isReturnList), this.next.click()]);
    await this.loading.waitFor({ state: 'detached' });
  }

  /** Recorre las páginas hasta que la fila del préstamo es visible (la lista trae todos los pendientes del stack). */
  async reveal(id: number): Promise<Locator> {
    const row = this.row(id);
    for (let guard = 0; guard < 50; guard++) {
      if (await row.isVisible()) return row;
      if (!(await this.next.isVisible()) || !(await this.next.isEnabled())) break;
      await this.goNext();
    }
    await row.waitFor({ state: 'visible' });
    return row;
  }

  /** Registrar devolución -> rellena unidades (y observación) -> Continuar. No confirma. */
  async fill(
    id: number,
    equipmentId: number,
    units: {
      good: number;
      defective?: number;
      notes?: string;
      damaged?: number;
      notesDamaged?: string;
      lost?: number;
      notesLost?: string;
    },
  ): Promise<void> {
    await this.good(id, equipmentId).fill(String(units.good));
    await this.defective(id, equipmentId).fill(String(units.defective ?? 0));
    if (units.notes !== undefined) await this.notes(id, equipmentId).fill(units.notes);
    await this.damaged(id, equipmentId).fill(String(units.damaged ?? 0));
    if (units.notesDamaged !== undefined)
      await this.notesDamaged(id, equipmentId).fill(units.notesDamaged);
    await this.lost(id, equipmentId).fill(String(units.lost ?? 0));
    if (units.notesLost !== undefined) await this.notesLost(id, equipmentId).fill(units.notesLost);
  }

  /** Pulsa "Confirmar devolución" y devuelve la respuesta de POST /api/loans/{id}/return. */
  async confirmAndWait(id: number): Promise<Response> {
    const [response] = await Promise.all([
      this.browserPage.waitForResponse(
        (r) => r.url().endsWith(`/api/loans/${id}/return`) && r.request().method() === 'POST',
      ),
      this.confirm(id).click(),
    ]);
    return response;
  }
}
