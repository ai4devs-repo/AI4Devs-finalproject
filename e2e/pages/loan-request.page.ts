import { type Locator, type Page, type Response } from '@playwright/test';

/** Formulario "Solicitar préstamo" (HU-04), en /loans/new. */
export class LoanRequestPage {
  readonly page: Locator;
  readonly form: Locator;
  readonly start: Locator;
  readonly end: Locator;
  readonly startError: Locator;
  readonly endError: Locator;
  readonly cart: Locator;
  readonly cartEmpty: Locator;
  readonly cartError: Locator;
  readonly formError: Locator;
  readonly warning: Locator;
  readonly submit: Locator;
  readonly addQuery: Locator;
  readonly addSearch: Locator;

  constructor(private readonly browserPage: Page) {
    this.page = browserPage.getByTestId('page-loan-request');
    this.form = browserPage.getByTestId('loan-request-form');
    this.start = browserPage.getByTestId('loan-start');
    this.end = browserPage.getByTestId('loan-end');
    this.startError = browserPage.getByTestId('loan-start-error');
    this.endError = browserPage.getByTestId('loan-end-error');
    this.cart = browserPage.getByTestId('loan-cart');
    this.cartEmpty = browserPage.getByTestId('loan-cart-empty');
    this.cartError = browserPage.getByTestId('loan-cart-error');
    this.formError = browserPage.getByTestId('loan-request-error');
    this.warning = browserPage.getByTestId('loan-request-warning');
    this.submit = browserPage.getByTestId('loan-submit');
    this.addQuery = browserPage.getByTestId('loan-add-q');
    this.addSearch = browserPage.getByTestId('loan-add-search');
  }

  cartItem(equipmentId: number): Locator {
    return this.browserPage.getByTestId(`cart-item-${equipmentId}`);
  }

  quantity(equipmentId: number): Locator {
    return this.browserPage.getByTestId(`cart-qty-${equipmentId}`);
  }

  itemError(equipmentId: number): Locator {
    return this.browserPage.getByTestId(`cart-error-${equipmentId}`);
  }

  addResult(equipmentId: number): Locator {
    return this.browserPage.getByTestId(`add-result-${equipmentId}`);
  }

  addButton(equipmentId: number): Locator {
    return this.browserPage.getByTestId(`add-button-${equipmentId}`);
  }

  async setRange(from: string, to: string): Promise<void> {
    await this.start.fill(from);
    await this.end.fill(to);
  }

  /** Busca por nombre en "Agregar otro equipo" (usa el rango del formulario). */
  async searchToAdd(name: string): Promise<void> {
    await this.addQuery.fill(name);
    await this.addSearch.click();
  }

  /** Pulsa "Enviar solicitud" y devuelve la respuesta de POST /api/loans (null si el formulario no llegó a enviar). */
  async submitAndWait(): Promise<Response> {
    const [response] = await Promise.all([
      this.browserPage.waitForResponse(
        (r) => new URL(r.url()).pathname === '/api/loans' && r.request().method() === 'POST',
      ),
      this.submit.click(),
    ]);
    return response;
  }
}
