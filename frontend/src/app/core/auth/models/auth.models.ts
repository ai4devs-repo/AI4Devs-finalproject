import { Role } from '../../../shared/models/role';

export interface LoginRequest {
  email: string;
  password: string;
  replaceExistingSession?: boolean;
}

/** Usuario autenticado dentro de `AuthResponse`. */
export interface AuthUser {
  id: number;
  fullName: string;
  role: Role;
}

export interface AuthResponse {
  accessToken: string;
  tokenType: 'Bearer';
  expiresAt: string;
  sessionExpiresAt: string;
  user: AuthUser;
}

/** Respuesta de `GET /api/auth/me`. */
export interface UserResponse {
  id: number;
  fullName: string;
  email: string;
  role: Role;
}
