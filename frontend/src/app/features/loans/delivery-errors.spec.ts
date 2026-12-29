import { ApiError } from '../../core/errors/api-error';
import { toDeliveryError } from './delivery-errors';

describe('toDeliveryError', () => {
  it('traduce los 409 de la entrega', () => {
    expect(toDeliveryError(new ApiError('x', 409, 'LOAN_NOT_STARTED')).message).toBe(
      'El préstamo aún no inicia',
    );
    expect(toDeliveryError(new ApiError('x', 409, 'SERVICE_NOT_STARTED')).message).toBe(
      'El servicio inicia a las 8:00 AM',
    );
    const stale = toDeliveryError(new ApiError('x', 409, 'LOAN_NOT_APPROVED'));
    expect(stale.message).toMatch(/^Solo se entregan préstamos aprobados/);
    expect(stale.stale).toBe(true);
  });

  it('detalla las unidades insuficientes por equipo', () => {
    const err = new ApiError(
      'x',
      409,
      'INSUFFICIENT_UNITS',
      null,
      [],
      [{ equipmentId: 3, name: 'Trípode', requested: 2, available: 1 }],
    );
    const mapped = toDeliveryError(err);
    expect(mapped.message).toBe('Unidades insuficientes');
    expect(mapped.shortages).toEqual(['Trípode: pide 2 y hay 1 disponibles']);
    expect(mapped.stale).toBe(false);
  });

  it('usa un mensaje genérico ante errores desconocidos', () => {
    expect(toDeliveryError(new Error('boom')).message).toBe('No se pudo registrar la entrega');
  });
});
