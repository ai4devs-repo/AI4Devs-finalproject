import { LoanStatus } from '../../models/loan-status';
import { IconName } from '../icon/icon-registry';

export type BadgeTone = 'info' | 'primary' | 'success' | 'warning' | 'danger' | 'neutral';

export interface BadgePreset {
  readonly tone: BadgeTone;
  readonly icon: IconName;
}

export const LOAN_STATUS_BADGES: Record<LoanStatus, BadgePreset> = {
  SOLICITADO: { tone: 'info', icon: 'clock' },
  APROBADO: { tone: 'primary', icon: 'check' },
  ENTREGADO: { tone: 'warning', icon: 'package' },
  DEVUELTO: { tone: 'success', icon: 'undo' },
  VENCIDO: { tone: 'danger', icon: 'alert-triangle' },
  RECHAZADO: { tone: 'neutral', icon: 'x-circle' },
  CANCELADO: { tone: 'neutral', icon: 'ban' },
};

export type EquipmentState = 'available' | 'soldout' | 'unavailable';

export const EQUIPMENT_STATE_BADGES: Record<EquipmentState, BadgePreset> = {
  available: { tone: 'success', icon: 'box' },
  soldout: { tone: 'warning', icon: 'calendar-x' },
  unavailable: { tone: 'neutral', icon: 'wrench' },
};

/** Estado de inventario (DISPONIBLE / MANTENIMIENTO) a su estado visual. */
export const EQUIPMENT_STATUS_TO_STATE: Record<'DISPONIBLE' | 'MANTENIMIENTO', EquipmentState> = {
  DISPONIBLE: 'available',
  MANTENIMIENTO: 'unavailable',
};
