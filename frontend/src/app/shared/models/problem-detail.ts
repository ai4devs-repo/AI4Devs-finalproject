export interface FieldError {
  field: string;
  message: string;
}

export interface InsufficientUnitsItem {
  equipmentId: number;
  name?: string;
  requested?: number;
  available: number;
}

/** Cuerpo `application/problem+json` que devuelve el backend (plan técnico 3.3). */
export interface ProblemDetail {
  type: string;
  title: string;
  status: number;
  detail: string;
  instance: string;
  code: string;
  requestId: string;
  timestamp: string;
  errors?: FieldError[];
  items?: InsufficientUnitsItem[];
}
