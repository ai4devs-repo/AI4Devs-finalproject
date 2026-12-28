import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  Injector,
  inject,
  signal,
} from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';

import { AuthService } from '../../core/auth/auth.service';
import { ApiError } from '../../core/errors/api-error';
import { focusFirstInvalid } from '../../shared/ui/a11y/focus-first-invalid';
import { AlertComponent } from '../../shared/ui/alert/alert.component';
import { IconComponent } from '../../shared/ui/icon/icon.component';

export const INVALID_CREDENTIALS_MESSAGE = 'Credenciales inválidas';
export const DEFAULT_HOME = '/catalog';

/** Solo se aceptan rutas internas absolutas (evita redirecciones abiertas). */
export function safeReturnUrl(value: string | null): string {
  return value !== null && value.startsWith('/') && !value.startsWith('//') ? value : DEFAULT_HOME;
}

@Component({
  selector: 'app-login',
  imports: [ReactiveFormsModule, RouterLink, AlertComponent, IconComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './auth-page.scss',
  template: `
    <section class="auth stack" data-testid="page-login">
      <div class="auth-brand">
        <span class="auth-brand-name"><app-icon name="package" />PrestaLab</span>
        <p class="auth-brand-tagline">Préstamo de equipos y recursos académicos</p>
      </div>
      <div class="card stack">
        <h1 class="auth-title">Iniciar sesión</h1>
        @if (registered) {
          <app-alert tone="success" role="status" data-testid="login-registered">
            Tu cuenta fue creada. Inicia sesión para continuar.
          </app-alert>
        }
        @if (sessionMessage(); as message) {
          <app-alert tone="warning" role="alert" data-testid="login-session-message">{{
            message
          }}</app-alert>
        }
        <form
          [formGroup]="form"
          (ngSubmit)="submit()"
          novalidate
          class="auth-form"
          data-testid="login-form"
        >
          @if (formError(); as message) {
            <app-alert tone="error" role="alert" data-testid="login-error">{{ message }}</app-alert>
          }

          <div class="field">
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
              <p
                id="login-email-error"
                class="field-error"
                role="alert"
                data-testid="login-email-error"
              >
                <app-icon name="alert-circle" />Ingresa tu correo
              </p>
            }
          </div>

          <div class="field">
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
              <p
                id="login-password-error"
                class="field-error"
                role="alert"
                data-testid="login-password-error"
              >
                <app-icon name="alert-circle" />Ingresa tu contraseña
              </p>
            }
          </div>

          <button
            type="submit"
            class="auth-submit"
            [disabled]="loading()"
            data-testid="login-submit"
          >
            {{ loading() ? 'Ingresando...' : 'Iniciar sesión' }}
          </button>
        </form>
      </div>
      <p class="auth-switch">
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
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly injector = inject(Injector);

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
      focusFirstInvalid(this.host.nativeElement, this.injector);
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
