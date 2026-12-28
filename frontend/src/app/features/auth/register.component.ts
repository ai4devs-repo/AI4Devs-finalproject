import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';
import {
  AbstractControl,
  FormBuilder,
  ReactiveFormsModule,
  ValidationErrors,
  Validators,
} from '@angular/forms';
import { Router, RouterLink } from '@angular/router';

import { ApiError } from '../../core/errors/api-error';
import { AuthApiService } from './auth-api.service';

const INSTITUTIONAL_DOMAIN = '@institucion.edu';
const PASSWORD_MESSAGE = 'La contraseña debe tener al menos 8 caracteres, una letra y un número';

export function institutionalEmailValidator(
  control: AbstractControl<string>,
): ValidationErrors | null {
  const value = (control.value ?? '').trim().toLowerCase();
  if (!value) {
    return null;
  }
  return value.endsWith(INSTITUTIONAL_DOMAIN) && value.length > INSTITUTIONAL_DOMAIN.length
    ? null
    : { institutional: true };
}

export function passwordPolicyValidator(control: AbstractControl<string>): ValidationErrors | null {
  const value = control.value ?? '';
  if (!value) {
    return null;
  }
  return value.length >= 8 && /[A-Za-z]/.test(value) && /\d/.test(value) ? null : { policy: true };
}

type FieldName = 'fullName' | 'email' | 'password';

@Component({
  selector: 'app-register',
  imports: [ReactiveFormsModule, RouterLink],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <section data-testid="page-register">
      <h2>Crear cuenta</h2>
      <form [formGroup]="form" (ngSubmit)="submit()" novalidate data-testid="register-form">
        @if (formError(); as message) {
          <p role="alert" data-testid="register-error">{{ message }}</p>
        }

        <div>
          <label for="register-fullName">Nombre completo</label>
          <input
            id="register-fullName"
            type="text"
            formControlName="fullName"
            autocomplete="name"
            maxlength="120"
            data-testid="register-fullName"
            [attr.aria-invalid]="errorFor('fullName') ? 'true' : null"
            [attr.aria-describedby]="errorFor('fullName') ? 'register-fullName-error' : null"
          />
          @if (errorFor('fullName'); as message) {
            <p id="register-fullName-error" role="alert" data-testid="register-fullName-error">
              {{ message }}
            </p>
          }
        </div>

        <div>
          <label for="register-email">Correo institucional</label>
          <input
            id="register-email"
            type="email"
            formControlName="email"
            autocomplete="email"
            maxlength="150"
            data-testid="register-email"
            [attr.aria-invalid]="errorFor('email') ? 'true' : null"
            [attr.aria-describedby]="errorFor('email') ? 'register-email-error' : null"
          />
          @if (errorFor('email'); as message) {
            <p id="register-email-error" role="alert" data-testid="register-email-error">
              {{ message }}
            </p>
          }
        </div>

        <div>
          <label for="register-password">Contraseña</label>
          <input
            id="register-password"
            type="password"
            formControlName="password"
            autocomplete="new-password"
            maxlength="72"
            data-testid="register-password"
            [attr.aria-invalid]="errorFor('password') ? 'true' : null"
            [attr.aria-describedby]="errorFor('password') ? 'register-password-error' : null"
          />
          @if (errorFor('password'); as message) {
            <p id="register-password-error" role="alert" data-testid="register-password-error">
              {{ message }}
            </p>
          }
        </div>

        <button type="submit" [disabled]="loading()" data-testid="register-submit">
          {{ loading() ? 'Creando cuenta...' : 'Crear cuenta' }}
        </button>
      </form>
      <p>
        ¿Ya tienes cuenta?
        <a routerLink="/login" data-testid="register-login-link">Inicia sesión</a>
      </p>
    </section>
  `,
})
export class RegisterComponent {
  private readonly fb = inject(FormBuilder).nonNullable;
  private readonly authApi = inject(AuthApiService);
  private readonly router = inject(Router);

  readonly loading = signal(false);
  readonly formError = signal<string | null>(null);
  private readonly serverErrors = signal<Partial<Record<FieldName, string>>>({});

  readonly form = this.fb.group({
    fullName: this.fb.control('', [Validators.required, Validators.maxLength(120)]),
    email: this.fb.control('', [
      Validators.required,
      Validators.maxLength(150),
      institutionalEmailValidator,
    ]),
    password: this.fb.control('', [
      Validators.required,
      Validators.maxLength(72),
      passwordPolicyValidator,
    ]),
  });

  constructor() {
    this.form.valueChanges.subscribe(() => {
      if (Object.keys(this.serverErrors()).length > 0) {
        this.serverErrors.set({});
      }
    });
  }

  errorFor(name: FieldName): string | null {
    const control = this.form.controls[name];
    const server = this.serverErrors()[name];
    if (server) {
      return server;
    }
    if (!control.invalid || !(control.touched || control.dirty)) {
      return null;
    }
    const errors = control.errors ?? {};
    if (errors['required']) {
      return {
        fullName: 'Ingresa tu nombre completo',
        email: 'Ingresa tu correo institucional',
        password: 'Ingresa una contraseña',
      }[name];
    }
    if (errors['institutional']) {
      return 'Usa tu correo institucional';
    }
    if (errors['policy']) {
      return PASSWORD_MESSAGE;
    }
    if (errors['maxlength']) {
      return 'El valor supera la longitud máxima permitida';
    }
    return null;
  }

  submit(): void {
    this.formError.set(null);
    this.serverErrors.set({});
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      return;
    }
    if (this.loading()) {
      return;
    }
    const { fullName, email, password } = this.form.getRawValue();
    this.loading.set(true);
    this.authApi.register({ fullName: fullName.trim(), email: email.trim(), password }).subscribe({
      next: () => {
        this.loading.set(false);
        void this.router.navigate(['/login'], { queryParams: { registered: 'true' } });
      },
      error: (error: unknown) => {
        this.loading.set(false);
        this.handleError(error);
      },
    });
  }

  private handleError(error: unknown): void {
    if (!(error instanceof ApiError)) {
      this.formError.set('No se pudo completar el registro. Inténtalo de nuevo');
      return;
    }
    if (error.code === 'EMAIL_ALREADY_REGISTERED') {
      this.serverErrors.set({ email: error.message });
      return;
    }
    if (error.status === 429 || error.code === 'TOO_MANY_ATTEMPTS') {
      this.formError.set(error.message);
      return;
    }
    const mapped: Partial<Record<FieldName, string>> = {};
    for (const fieldError of error.fieldErrors) {
      if (fieldError.field in this.form.controls) {
        mapped[fieldError.field as FieldName] ??= fieldError.message;
      }
    }
    if (Object.keys(mapped).length > 0) {
      this.serverErrors.set(mapped);
      return;
    }
    this.formError.set(error.message);
  }
}
