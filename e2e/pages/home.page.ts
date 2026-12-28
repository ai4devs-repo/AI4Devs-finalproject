import { type Locator, type Page } from '@playwright/test';

export class HomePage {
  readonly title: Locator;

  constructor(private readonly page: Page) {
    this.title = page.getByTestId('app-title');
  }

  async goto(): Promise<void> {
    await this.page.goto('/');
  }
}
