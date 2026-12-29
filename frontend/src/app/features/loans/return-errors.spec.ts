import { ApiError } from '../../core/errors/api-error';
import { toReturnError } from './return-errors';

describe('toReturnError', () => {
  it('traduce el desajuste de cantidades', () => {
    expect(toReturnError(new ApiError('x', 400, 'RETURN_QUANTITIES_MISMATCH')).message).toBe(
      'Las unidades indicadas no coinciden con las prestadas',
    );
  });

  it('lista los errores de campo de VALIDATION_ERROR', () => {
    const mapped = toReturnError(
      new ApiError('x', 400, 'VALIDATION_ERROR', null, [
        { field: 'items[0].lines[0].notes', message: 'La observación es obligatoria' },
      ]),
    );
    expect(mapped.details).toEqual(['La observación es obligatoria']);
    expect(mapped.stale).toBe(false);
  });

  it('marca como desactualizados el 409 y el 404', () => {
    const notDelivered = toReturnError(new ApiError('x', 409, 'LOAN_NOT_DELIVERED'));
    expect(notDelivered.message).toMatch(/^El préstamo no ha sido entregado/);
    expect(notDelivered.stale).toBe(true);
    expect(toReturnError(new ApiError('x', 409, 'CONCURRENT_MODIFICATION')).stale).toBe(true);
    expect(toReturnError(new ApiError('x', 404, 'LOAN_NOT_FOUND')).stale).toBe(true);
  });

  it('usa un mensaje genérico ante un error desconocido', () => {
    expect(toReturnError(new Error('boom')).message).toBe('No se pudo registrar la devolución');
  });
});
