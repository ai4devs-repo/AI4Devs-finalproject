import { LOAN_STATUSES } from '../../models/loan-status';
import {
  EQUIPMENT_STATE_BADGES,
  EQUIPMENT_STATUS_TO_STATE,
  LOAN_STATUS_BADGES,
} from './badge-presets';
import { ICONS } from '../icon/icon-registry';

describe('badge-presets', () => {
  it('cubre los siete estados reales de préstamo', () => {
    expect(Object.keys(LOAN_STATUS_BADGES).sort()).toEqual([...LOAN_STATUSES].sort());
  });

  it('los 10 iconos de estado (7 de préstamo y 3 de equipo) son distintos', () => {
    const icons = [
      ...Object.values(LOAN_STATUS_BADGES),
      ...Object.values(EQUIPMENT_STATE_BADGES),
    ].map((preset) => preset.icon);
    expect(icons.length).toBe(10);
    expect(new Set(icons).size).toBe(10);
    icons.forEach((icon) => expect(ICONS[icon]).toBeDefined());
  });

  it('los estados de inventario se asignan a available y unavailable', () => {
    expect(EQUIPMENT_STATUS_TO_STATE.DISPONIBLE).toBe('available');
    expect(EQUIPMENT_STATUS_TO_STATE.MANTENIMIENTO).toBe('unavailable');
  });
});
