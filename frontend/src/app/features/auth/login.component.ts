import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';

import { AuthService } from '../../core/auth/auth.service';
import { ApiError } from '../../core/errors/api-error';

export const INVALID_CREDENTIALS_MESSAGE = 'Credenciales inválidas';
export const DEFAULT_HOME = '/catalog';

/** Solo se aceptan rutas internas absolutas (evita redirecciones abiertas). */
export function safeReturnUrl(value: string | null): string {
  return value !== null && value.startsWith('/') && !value.startsWith('//') ? value : DEFAULT_HOME;
}

@Component({
  selector: 'app-login',
  imports: [ReactiveFormsModule, RouterLink],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <section data-testid="page-login">
      <h2>Iniciar sesión</h2>
      @if (registered) {
        <p role="status" data-testid="login-registered">
          Tu cuenta fue creada. Inicia sesión para continuar.
        </p>
      }
      @if (sessionMessage(); as message) {
        <p role="alert" data-testid="login-session-message">{{ message }}</p>
      }
      <form [formGroup]="form" (ngSubmit)="submit()" novalidate data-testid="login-form">
        @if (formError(); as message) {
          <p role="alert" data-testid="login-error">{{ message }}</p>
        }

        <div>
          <label for="login-email">Correo</label>
          <input
            id="login-email"
            type="email"
            formControlName="email"
            autocomplete="username"
            maxlength="150"
            data-testid="login-email"
            [attr.aria-invalid]="showError('email') ? 'true' : null"
            [attr.aria-describedby]="showError('email') ? 'login-email-error' : null"
          />
          @if (showError('email')) {
            <p id="login-email-error" role="alert" data-testid="login-email-error">
              Ingresa tu correo
            </p>
          }
        </div>

        <div>
          <label for="login-password">Contraseña</label>
          <input
            id="login-password"
            type="password"
            formControlName="password"
            autocomplete="current-password"
            maxlength="72"
            data-testid="login-password"
            [attr.aria-invalid]="showError('password') ? 'true' : null"
            [attr.aria-describedby]="showError('password') ? 'login-password-error' : null"
          />
          @if (showError('password')) {
            <p id="login-password-error" role="alert" data-testid="login-password-error">
              Ingresa tu contraseña
            </p>
          }
        </div>

        <button type="submit" [disabled]="loading()" data-testid="login-submit">
          {{ loading() ? 'Ingresando...' : 'Iniciar sesión' }}
        </button>
      </form>
      <p>
        ¿No tienes cuenta?
        <a routerLink="/register" data-testid="login-register-link">Crear cuenta</a>
      </p>
    </section>
  `,
})
export class LoginComponent {
  private readonly fb = inject(FormBuilder).nonNullable;
  private readonly auth = inject(AuthService);
  private readonly router = inject(Router);
  private readonly route = inject(ActivatedRoute);

  readonly registered = this.route.snapshot.queryParamMap.get('registered') === 'true';
  private readonly returnUrl = safeReturnUrl(this.route.snapshot.queryParamMap.get('returnUrl'));

  readonly loading = signal(false);
  readonly formError = signal<string | null>(null);
  readonly sessionMessage = signal<string | null>(this.auth.consumeSessionMessage());

  readonly form = this.fb.group({
    email: this.fb.control('', [Validators.required, Validators.maxLength(150)]),
    password: this.fb.control('', [Validators.required, Validators.maxLength(72)]),
  });

  showError(name: 'email' | 'password'): boolean {
    const control = this.form.controls[name];
    return control.invalid && (control.touched || control.dirty);
  }

  submit(): void {
    this.formError.set(null);
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      return;
    }
    if (this.loading()) {
      return;
    }
    const { email, password } = this.form.getRawValue();
    this.loading.set(true);
    this.sessionMessage.set(null);
    this.auth.login({ email: email.trim(), password }).subscribe({
      next: () => {
        this.loading.set(false);
        void this.router.navigateByUrl(this.returnUrl);
      },
      error: (error: unknown) => {
        this.loading.set(false);
        this.formError.set(this.messageFor(error));
      },
    });
  }

  /** Nunca distingue qué dato falló: todo 401 se muestra como mensaje genérico. */
  private messageFor(error: unknown): string {
    if (!(error instanceof ApiError)) {
      return 'No se pudo iniciar sesión. Inténtalo de nuevo';
    }
    if (error.status === 401) {
      return INVALID_CREDENTIALS_MESSAGE;
    }
    return error.message;
  }
}
