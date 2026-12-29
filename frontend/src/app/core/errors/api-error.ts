import {
  FieldError,
  InsufficientUnitsItem,
  ProblemDetail,
} from '../../shared/models/problem-detail';

/** Error de API ya traducido a un mensaje en español listo para mostrar. */
export class ApiError extends Error {
  constructor(
    message: string,
    readonly status: number,
    readonly code: string,
    readonly requestId: string | null = null,
    readonly fieldErrors: FieldError[] = [],
    readonly items: InsufficientUnitsItem[] = [],
    readonly problem: ProblemDetail | null = null,
  ) {
    super(message);
    this.name = 'ApiError';
  }
}
