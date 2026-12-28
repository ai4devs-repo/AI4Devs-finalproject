import { type Locator, type Page, type Response } from '@playwright/test';

export class LoginPage {
  readonly page: Locator;
  readonly form: Locator;
  readonly email: Locator;
  readonly password: Locator;
  readonly submitButton: Locator;
  readonly error: Locator;
  readonly registeredNotice: Locator;
  readonly sessionMessage: Locator;
  readonly registerLink: Locator;

  constructor(private readonly browserPage: Page) {
    this.page = browserPage.getByTestId('page-login');
    this.form = browserPage.getByTestId('login-form');
    this.email = browserPage.getByTestId('login-email');
    this.password = browserPage.getByTestId('login-password');
    this.submitButton = browserPage.getByTestId('login-submit');
    this.error = browserPage.getByTestId('login-error');
    this.registeredNotice = browserPage.getByTestId('login-registered');
    this.sessionMessage = browserPage.getByTestId('login-session-message');
    this.registerLink = browserPage.getByTestId('login-register-link');
  }

  async goto(query = ''): Promise<void> {
    await this.browserPage.goto(`/login${query}`);
  }

  async fill(email: string, password: string): Promise<void> {
    await this.email.fill(email);
    await this.password.fill(password);
  }

  /** Envía el formulario y devuelve la respuesta de POST /api/auth/login. */
  async submitAndWaitForResponse(): Promise<Response> {
    const [response] = await Promise.all([
      this.browserPage.waitForResponse(
        (r) => r.url().endsWith('/api/auth/login') && r.request().method() === 'POST',
      ),
      this.submitButton.click(),
    ]);
    return response;
  }
}
