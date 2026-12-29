import { Mock, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { of, throwError } from 'rxjs';

import { ApiError } from '../../core/errors/api-error';
import { AuthApiService } from './auth-api.service';
import { RegisterComponent } from './register.component';

describe('RegisterComponent', () => {
  let fixture: ComponentFixture<RegisterComponent>;
  let register: Mock;
  let router: Router;

  const text = (id: string): string | null =>
    fixture.nativeElement.querySelector(`[data-testid="${id}"]`)?.textContent?.trim() ?? null;

  const fill = (name: string, value: string): void => {
    const input: HTMLInputElement = fixture.nativeElement.querySelector(
      `[data-testid="register-${name}"]`,
    );
    input.value = value;
    input.dispatchEvent(new Event('input'));
    input.dispatchEvent(new Event('blur'));
  };

  const submit = (): void => {
    fixture.nativeElement.querySelector('[data-testid="register-submit"]').click();
    fixture.detectChanges();
  };

  const fillValid = (): void => {
    fill('fullName', 'Ana Pérez');
    fill('email', 'ana@institucion.edu');
    fill('password', 'Clave2024');
  };

  beforeEach(() => {
    register = vi.fn();
    TestBed.configureTestingModule({
      providers: [provideRouter([]), { provide: AuthApiService, useValue: { register } }],
    });
    router = TestBed.inject(Router);
    vi.spyOn(router, 'navigate').mockResolvedValue(true);
    fixture = TestBed.createComponent(RegisterComponent);
    fixture.detectChanges();
  });

  it('muestra errores de campos obligatorios y no llama al backend', () => {
    submit();
    expect(text('register-fullName-error')).toBe('Ingresa tu nombre completo');
    expect(text('register-email-error')).toBe('Ingresa tu correo institucional');
    expect(text('register-password-error')).toBe('Ingresa una contraseña');
    expect(register).not.toHaveBeenCalled();
  });

  it('rechaza correo no institucional', () => {
    fillValid();
    fill('email', 'ana@gmail.com');
    submit();
    expect(text('register-email-error')).toBe('Usa tu correo institucional');
    expect(register).not.toHaveBeenCalled();
  });

  it('rechaza contraseña que no cumple la política', () => {
    for (const bad of ['abc123', 'abcdefgh', '12345678']) {
      fillValid();
      fill('password', bad);
      submit();
      expect(text('register-password-error')).toBe(
        'La contraseña debe tener al menos 8 caracteres, una letra y un número',
      );
    }
    expect(register).not.toHaveBeenCalled();
  });

  it('registra y navega a /login', () => {
    register.mockReturnValue(
      of({ id: 1, fullName: 'Ana Pérez', email: 'ana@institucion.edu', role: 'ESTUDIANTE' }),
    );
    fillValid();
    submit();
    expect(register).toHaveBeenCalledWith({
      fullName: 'Ana Pérez',
      email: 'ana@institucion.edu',
      password: 'Clave2024',
    });
    expect(router.navigate).toHaveBeenCalledWith(['/login'], {
      queryParams: { registered: 'true' },
    });
  });

  it('CA5 - no ofrece elegir rol y la petición no envía rol', () => {
    register.mockReturnValue(
      of({ id: 1, fullName: 'Ana Pérez', email: 'ana@institucion.edu', role: 'ESTUDIANTE' }),
    );
    const root: HTMLElement = fixture.nativeElement;
    expect(
      root.querySelectorAll('select, input[type="radio"], input[type="checkbox"]').length,
    ).toBe(0);
    expect(root.textContent).not.toMatch(/ENCARGADO|ADMIN/);
    fillValid();
    submit();
    const payload = register.mock.calls[0][0] as Record<string, unknown>;
    expect(Object.keys(payload).sort()).toEqual(['email', 'fullName', 'password']);
  });

  it('muestra el mensaje de correo ya registrado en el campo correo', () => {
    register.mockReturnValue(
      throwError(
        () =>
          new ApiError(
            'Ya existe una cuenta asociada a ese correo',
            409,
            'EMAIL_ALREADY_REGISTERED',
          ),
      ),
    );
    fillValid();
    submit();
    expect(text('register-email-error')).toBe('Ya existe una cuenta asociada a ese correo');
    expect(router.navigate).not.toHaveBeenCalled();
  });

  it('asigna errores por campo del backend', () => {
    register.mockReturnValue(
      throwError(
        () =>
          new ApiError('La solicitud tiene datos inválidos', 400, 'VALIDATION_ERROR', null, [
            { field: 'email', message: 'Usa tu correo institucional' },
          ]),
      ),
    );
    fillValid();
    submit();
    expect(text('register-email-error')).toBe('Usa tu correo institucional');
  });

  it('muestra el mensaje general ante 429 y reactiva el botón', () => {
    register.mockReturnValue(
      throwError(
        () =>
          new ApiError(
            'Demasiados intentos. Inténtalo de nuevo más tarde',
            429,
            'TOO_MANY_ATTEMPTS',
          ),
      ),
    );
    fillValid();
    submit();
    expect(text('register-error')).toBe('Demasiados intentos. Inténtalo de nuevo más tarde');
    expect(fixture.nativeElement.querySelector('[data-testid="register-submit"]').disabled).toBe(
      false,
    );
  });

  it('al enviar con errores enfoca el primer campo inválido', async () => {
    document.body.appendChild(fixture.nativeElement);
    submit();
    await fixture.whenStable();
    const first = fixture.nativeElement.querySelector('[data-testid="register-fullName"]');
    expect(first.getAttribute('aria-invalid')).toBe('true');
    expect(first.getAttribute('aria-describedby')).toBe('register-fullName-error');
    expect(document.activeElement).toBe(first);
    fixture.nativeElement.remove();
  });
});
