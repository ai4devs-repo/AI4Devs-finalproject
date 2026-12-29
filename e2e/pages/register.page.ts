import { type Locator, type Page, type Response } from '@playwright/test';

export class RegisterPage {
  readonly page: Locator;
  readonly form: Locator;
  readonly fullName: Locator;
  readonly email: Locator;
  readonly password: Locator;
  readonly fullNameError: Locator;
  readonly emailError: Locator;
  readonly passwordError: Locator;
  readonly formError: Locator;
  readonly submitButton: Locator;
  readonly loginLink: Locator;

  constructor(private readonly browserPage: Page) {
    this.page = browserPage.getByTestId('page-register');
    this.form = browserPage.getByTestId('register-form');
    this.fullName = browserPage.getByTestId('register-fullName');
    this.email = browserPage.getByTestId('register-email');
    this.password = browserPage.getByTestId('register-password');
    this.fullNameError = browserPage.getByTestId('register-fullName-error');
    this.emailError = browserPage.getByTestId('register-email-error');
    this.passwordError = browserPage.getByTestId('register-password-error');
    this.formError = browserPage.getByTestId('register-error');
    this.submitButton = browserPage.getByTestId('register-submit');
    this.loginLink = browserPage.getByTestId('register-login-link');
  }

  async goto(): Promise<void> {
    await this.browserPage.goto('/register');
  }

  async fill(data: { fullName: string; email: string; password: string }): Promise<void> {
    await this.fullName.fill(data.fullName);
    await this.email.fill(data.email);
    await this.password.fill(data.password);
  }

  async submit(): Promise<void> {
    await this.submitButton.click();
  }

  /** Envía el formulario y devuelve la respuesta de POST /api/auth/register. */
  async submitAndWaitForResponse(): Promise<Response> {
    const [response] = await Promise.all([
      this.browserPage.waitForResponse(
        (r) => r.url().endsWith('/api/auth/register') && r.request().method() === 'POST',
      ),
      this.submit(),
    ]);
    return response;
  }
}
