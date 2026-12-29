import { type Locator, type Page, type Response, expect } from '@playwright/test';

export type AvailabilityState = 'available' | 'soldout' | 'unavailable';

/** Catálogo con búsqueda y disponibilidad por rango (HU-03), en /catalog. */
export class SearchPage {
  readonly page: Locator;
  readonly form: Locator;
  readonly q: Locator;
  readonly category: Locator;
  readonly from: Locator;
  readonly to: Locator;
  readonly fromError: Locator;
  readonly toError: Locator;
  readonly submit: Locator;
  readonly loading: Locator;
  readonly error: Locator;
  readonly retry: Locator;
  readonly empty: Locator;
  readonly results: Locator;
  readonly cards: Locator;
  readonly pager: Locator;
  readonly previous: Locator;
  readonly next: Locator;
  readonly pageInfo: Locator;

  constructor(private readonly browserPage: Page) {
    this.page = browserPage.getByTestId('page-search');
    this.form = browserPage.getByTestId('search-form');
    this.q = browserPage.getByTestId('search-q');
    this.category = browserPage.getByTestId('search-category');
    this.from = browserPage.getByTestId('search-from');
    this.to = browserPage.getByTestId('search-to');
    this.fromError = browserPage.getByTestId('search-from-error');
    this.toError = browserPage.getByTestId('search-to-error');
    this.submit = browserPage.getByTestId('search-submit');
    this.loading = browserPage.getByTestId('search-loading');
    this.error = browserPage.getByTestId('search-error');
    this.retry = browserPage.getByTestId('search-retry');
    this.empty = browserPage.getByTestId('search-empty');
    this.results = browserPage.getByTestId('search-results');
    this.cards = browserPage.locator('[data-testid^="equipment-card-"]');
    this.pager = browserPage.getByTestId('search-pager');
    this.previous = browserPage.getByTestId('search-prev');
    this.next = browserPage.getByTestId('search-next');
    this.pageInfo = browserPage.getByTestId('search-page-info');
  }

  card(id: number): Locator {
    return this.browserPage.getByTestId(`equipment-card-${id}`);
  }

  availability(id: number): Locator {
    return this.browserPage.getByTestId(`equipment-availability-${id}`);
  }

  requestLink(id: number): Locator {
    return this.browserPage.getByTestId(`equipment-request-${id}`);
  }

  /** Abre el catálogo por el menú (navegación en la SPA: conserva la sesión en memoria) y espera la primera página. */
  async open(): Promise<void> {
    await this.browserPage.getByTestId('nav-catalog').click();
    await expect(this.page).toBeVisible();
    await expect(this.loading).toHaveCount(0);
  }

  async setRange(from: string, to: string): Promise<void> {
    await this.from.fill(from);
    await this.to.fill(to);
  }

  /** Pulsa "Buscar" y devuelve la respuesta de GET /api/equipment que provoca. */
  async searchAndWait(): Promise<Response> {
    const [response] = await Promise.all([
      this.browserPage.waitForResponse(
        (r) => new URL(r.url()).pathname === '/api/equipment' && r.request().method() === 'GET',
      ),
      this.submit.click(),
    ]);
    return response;
  }

  /** Busca texto y rango (y categoría opcional) y espera los resultados ya pintados. */
  async search(options: { q?: string; category?: string; from: string; to: string }): Promise<Response> {
    await this.q.fill(options.q ?? '');
    await this.category.selectOption(options.category ? { label: options.category } : { value: '' });
    await this.setRange(options.from, options.to);
    const response = await this.searchAndWait();
    await expect(this.loading).toHaveCount(0);
    return response;
  }

  async expectAvailability(id: number, state: AvailabilityState, text: string | RegExp): Promise<void> {
    await expect(this.availability(id)).toHaveAttribute('data-state', state);
    await expect(this.availability(id)).toHaveText(text);
  }
}
