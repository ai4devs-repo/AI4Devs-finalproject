/**
 * Cuentas sembradas por `DemoAccountsSeeder` (perfil dev). La contraseña NO está en el repositorio:
 * llega por `SEED_PASSWORD`, la misma variable con la que se levantó el backend (desechable por entorno o CI).
 */
export type DemoRole = 'ESTUDIANTE' | 'ENCARGADO' | 'ADMIN';

export interface DemoAccount {
  email: string;
  fullName: string;
  role: DemoRole;
}

export const DEMO_ACCOUNTS: Record<'admin' | 'encargado1' | 'estudiante1', DemoAccount> = {
  admin: { email: 'admin.demo@institucion.edu', fullName: 'Administrador Demo', role: 'ADMIN' },
  encargado1: {
    email: 'encargado1.demo@institucion.edu',
    fullName: 'Encargado Uno Demo',
    role: 'ENCARGADO',
  },
  estudiante1: {
    email: 'estudiante1.demo@institucion.edu',
    fullName: 'Estudiante Uno Demo',
    role: 'ESTUDIANTE',
  },
};

export function seedPassword(): string {
  const value = process.env.SEED_PASSWORD;
  if (!value) {
    throw new Error(
      'Falta SEED_PASSWORD: define la misma contraseña con la que se levantó el backend (perfil dev) para usar las cuentas sembradas.',
    );
  }
  return value;
}
