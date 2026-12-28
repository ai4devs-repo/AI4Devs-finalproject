import { Mock, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ActivatedRoute, Router, convertToParamMap, provideRouter } from '@angular/router';
import { of, throwError } from 'rxjs';

import { AuthService } from '../../core/auth/auth.service';
import { ApiError } from '../../core/errors/api-error';
import { LoginComponent, safeReturnUrl } from './login.component';

describe('LoginComponent', () => {
  let fixture: ComponentFixture<LoginComponent>;
  let login: Mock;
  let router: Router;
  let sessionMessage: string | null;

  const text = (id: string): string | null =>
    fixture.nativeElement.querySelector(`[data-testid="${id}"]`)?.textContent?.trim() ?? null;

  const fill = (name: string, value: string): void => {
    const input: HTMLInputElement = fixture.nativeElement.querySelector(
      `[data-testid="login-${name}"]`,
    );
    input.value = value;
    input.dispatchEvent(new Event('input'));
    input.dispatchEvent(new Event('blur'));
  };

  const submit = (): void => {
    fixture.nativeElement.querySelector('[data-testid="login-submit"]').click();
    fixture.detectChanges();
  };

  const create = (query: Record<string, string> = {}): void => {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        {
          provide: ActivatedRoute,
          useValue: { snapshot: { queryParamMap: convertToParamMap(query) } },
        },
        { provide: AuthService, useValue: { login, consumeSessionMessage: () => sessionMessage } },
      ],
    });
    router = TestBed.inject(Router);
    vi.spyOn(router, 'navigateByUrl').mockResolvedValue(true);
    fixture = TestBed.createComponent(LoginComponent);
    fixture.detectChanges();
  };

  beforeEach(() => {
    login = vi.fn();
    sessionMessage = null;
  });

  it('valida campos obligatorios y no llama al backend', () => {
    create();
    submit();
    expect(text('login-email-error')).toBe('Ingresa tu correo');
    expect(text('login-password-error')).toBe('Ingresa tu contraseña');
    expect(login).not.toHaveBeenCalled();
  });

  it('inicia sesión y navega al catálogo por defecto', () => {
    login.mockReturnValue(of({}));
    create();
    fill('email', ' ana@institucion.edu ');
    fill('password', 'Clave2024');
    submit();
    expect(login).toHaveBeenCalledWith({ email: 'ana@institucion.edu', password: 'Clave2024' });
    expect(router.navigateByUrl).toHaveBeenCalledWith('/catalog');
  });

  it('vuelve a la ruta pedida si returnUrl es interna', () => {
    login.mockReturnValue(of({}));
    create({ returnUrl: '/loans/inbox' });
    fill('email', 'a@institucion.edu');
    fill('password', 'x');
    submit();
    expect(router.navigateByUrl).toHaveBeenCalledWith('/loans/inbox');
  });

  it('safeReturnUrl descarta URLs externas', () => {
    expect(safeReturnUrl('//evil.com')).toBe('/catalog');
    expect(safeReturnUrl('https://evil.com')).toBe('/catalog');
    expect(safeReturnUrl(null)).toBe('/catalog');
    expect(safeReturnUrl('/inventory')).toBe('/inventory');
  });

  it('muestra "Credenciales inválidas" ante 401, sea cual sea el motivo', () => {
    login.mockReturnValue(
      throwError(() => new ApiError('Cuenta bloqueada hasta las 3', 401, 'INVALID_CREDENTIALS')),
    );
    create();
    fill('email', 'nadie@institucion.edu');
    fill('password', 'x');
    submit();
    expect(text('login-error')).toBe('Credenciales inválidas');
    expect(router.navigateByUrl).not.toHaveBeenCalled();
    expect(fixture.nativeElement.querySelector('[data-testid="login-submit"]').disabled).toBe(
      false,
    );
  });

  it('muestra el mensaje del servidor ante 429', () => {
    login.mockReturnValue(
      throwError(
        () =>
          new ApiError(
            'Demasiados intentos. Inténtalo de nuevo más tarde',
            429,
            'TOO_MANY_ATTEMPTS',
          ),
      ),
    );
    create();
    fill('email', 'a@institucion.edu');
    fill('password', 'x');
    submit();
    expect(text('login-error')).toBe('Demasiados intentos. Inténtalo de nuevo más tarde');
  });

  it('muestra la bienvenida cuando registered=true', () => {
    create({ registered: 'true' });
    expect(text('login-registered')).toContain('Tu cuenta fue creada');
  });

  it('no muestra la bienvenida por defecto', () => {
    create();
    expect(text('login-registered')).toBeNull();
  });

  it('muestra el motivo del cierre de sesión forzado', () => {
    sessionMessage = 'Tu sesión expiró. Inicia sesión de nuevo';
    create();
    expect(text('login-session-message')).toBe('Tu sesión expiró. Inicia sesión de nuevo');
  });

  it('al enviar con errores marca los campos y enfoca el primero inválido', async () => {
    create();
    document.body.appendChild(fixture.nativeElement);
    submit();
    await fixture.whenStable();
    const email = fixture.nativeElement.querySelector('[data-testid="login-email"]');
    expect(email.getAttribute('aria-invalid')).toBe('true');
    expect(email.getAttribute('aria-describedby')).toBe('login-email-error');
    expect(document.activeElement).toBe(email);
    fixture.nativeElement.remove();
  });

  it('el aviso de credenciales inválidas es un alert y no hay checkbox', () => {
    login.mockReturnValue(throwError(() => new ApiError('x', 401, 'UNAUTHORIZED')));
    create();
    fill('email', 'ana@institucion.edu');
    fill('password', 'Clave2024');
    submit();
    expect(
      fixture.nativeElement.querySelector('[data-testid="login-error"]').getAttribute('role'),
    ).toBe('alert');
    expect(fixture.nativeElement.querySelector('input[type="checkbox"]')).toBeNull();
  });
});
