import { type Locator, type Page, type Response, expect } from '@playwright/test';

/** Inventario del catálogo (ENCARGADO/ADMIN) y su formulario de alta y edición. */
export class InventoryPage {
  readonly page: Locator;
  readonly newButton: Locator;
  readonly notice: Locator;
  readonly table: Locator;
  readonly pageInfo: Locator;
  readonly previous: Locator;
  readonly next: Locator;
  readonly form: Locator;
  readonly formTitle: Locator;
  readonly formError: Locator;
  readonly submit: Locator;
  readonly cancel: Locator;

  constructor(private readonly browserPage: Page) {
    this.page = browserPage.getByTestId('page-inventory');
    this.newButton = browserPage.getByTestId('inventory-new');
    this.notice = browserPage.getByTestId('inventory-notice');
    this.table = browserPage.getByTestId('inventory-table');
    this.pageInfo = browserPage.getByTestId('inventory-page-info');
    this.previous = browserPage.getByTestId('inventory-prev');
    this.next = browserPage.getByTestId('inventory-next');
    this.form = browserPage.getByTestId('equipment-form');
    this.formTitle = browserPage.getByTestId('equipment-form-title');
    this.formError = browserPage.getByTestId('equipment-form-error');
    this.submit = browserPage.getByTestId('equipment-submit');
    this.cancel = browserPage.getByTestId('equipment-cancel');
  }

  field(name: 'inventoryCode' | 'name' | 'description' | 'categoryId' | 'totalUnits' | 'status'): Locator {
    return this.browserPage.getByTestId(`equipment-${name}`);
  }

  fieldError(name: 'inventoryCode' | 'name' | 'description' | 'categoryId' | 'totalUnits' | 'status'): Locator {
    return this.browserPage.getByTestId(`equipment-${name}-error`);
  }

  /** Entra por el menú (navegación dentro de la SPA, conserva la sesión en memoria). */
  async open(): Promise<void> {
    await this.browserPage.getByTestId('nav-inventory').click();
    await expect(this.page).toBeVisible();
    await expect(this.table).toBeVisible();
  }

  async startCreate(): Promise<void> {
    await this.newButton.click();
    await expect(this.form).toBeVisible();
    await expect(this.formTitle).toHaveText('Nuevo equipo');
  }

  async fillForm(data: {
    inventoryCode?: string;
    name?: string;
    description?: string;
    category?: string;
    totalUnits?: number | string;
    status?: 'Disponible' | 'No disponible';
  }): Promise<void> {
    if (data.inventoryCode !== undefined) await this.field('inventoryCode').fill(data.inventoryCode);
    if (data.name !== undefined) await this.field('name').fill(data.name);
    if (data.description !== undefined) await this.field('description').fill(data.description);
    if (data.category !== undefined) await this.field('categoryId').selectOption({ label: data.category });
    if (data.totalUnits !== undefined) await this.field('totalUnits').fill(String(data.totalUnits));
    if (data.status !== undefined) await this.field('status').selectOption({ label: data.status });
  }

  /** Envía el formulario y devuelve la respuesta de POST/PUT /api/equipment. */
  async submitAndWaitForResponse(method: 'POST' | 'PUT'): Promise<Response> {
    const [response] = await Promise.all([
      this.browserPage.waitForResponse(
        (r) => /\/api\/equipment(\/\d+)?$/.test(r.url()) && r.request().method() === method,
      ),
      this.submit.click(),
    ]);
    return response;
  }

  retireButton(id: number): Locator {
    return this.browserPage.getByTestId(`inventory-retire-${id}`);
  }

  retireConfirm(id: number): Locator {
    return this.browserPage.getByTestId(`inventory-retire-confirm-${id}`);
  }

  retireCancel(id: number): Locator {
    return this.browserPage.getByTestId(`inventory-retire-cancel-${id}`);
  }

  retireError(id: number): Locator {
    return this.browserPage.getByTestId(`inventory-retire-error-${id}`);
  }

  /** Pide la baja, confirma y devuelve la respuesta de DELETE /api/equipment/{id}. */
  async retireAndWaitForResponse(id: number): Promise<Response> {
    await this.retireButton(id).click();
    await expect(this.retireConfirm(id)).toBeVisible();
    const [response] = await Promise.all([
      this.browserPage.waitForResponse(
        (r) => r.url().endsWith(`/api/equipment/${id}`) && r.request().method() === 'DELETE',
      ),
      this.retireConfirm(id).click(),
    ]);
    return response;
  }

  rows(): Locator {
    return this.browserPage.getByTestId(/^inventory-row-\d+$/);
  }

  /** Fila de un código de inventario; recorre las páginas del inventario con "Siguiente" hasta encontrarla. */
  async findRow(code: string): Promise<Locator> {
    await expect(this.table).toBeVisible();
    for (;;) {
      const row = this.rows().filter({ has: this.browserPage.getByTestId('inventory-code').getByText(code, { exact: true }) });
      if ((await row.count()) > 0) return row;
      if (await this.next.isDisabled()) {
        throw new Error(`El equipo ${code} no aparece en ninguna página del inventario`);
      }
      const [response] = await Promise.all([
        this.browserPage.waitForResponse((r) => r.url().includes('/api/equipment/inventory')),
        this.next.click(),
      ]);
      expect(response.status()).toBe(200);
      await expect(this.table).toBeVisible();
    }
  }
}
