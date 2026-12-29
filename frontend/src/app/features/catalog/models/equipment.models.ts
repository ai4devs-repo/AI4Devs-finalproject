export type EquipmentStatus = 'DISPONIBLE' | 'MANTENIMIENTO';

export const EQUIPMENT_STATUS_LABELS: Record<EquipmentStatus, string> = {
  DISPONIBLE: 'Disponible',
  MANTENIMIENTO: 'No disponible',
};

export interface CategoryResponse {
  id: number;
  name: string;
}

export interface EquipmentRequest {
  inventoryCode: string;
  name: string;
  description: string | null;
  categoryId: number;
  totalUnits: number;
  status: EquipmentStatus;
  /** Obligatoria solo en la edición (bloqueo optimista). */
  version?: number;
}

export interface EquipmentResponse {
  id: number;
  inventoryCode: string;
  name: string;
  description: string | null;
  categoryId: number;
  categoryName: string;
  totalUnits: number;
  committedUnits: number;
  status: EquipmentStatus;
  version: number;
  createdAt: string;
}

/** Equipo con las unidades disponibles en el rango consultado (GET /api/equipment). */
export interface EquipmentAvailabilityResponse {
  id: number;
  inventoryCode: string;
  name: string;
  description: string | null;
  categoryId: number;
  categoryName: string;
  status: EquipmentStatus;
  availableUnits: number;
  /** Unidades totales; 0 si se dieron de baja por daños o pérdidas. */
  totalUnits: number;
}

/** Filtros aplicados a la búsqueda con disponibilidad. */
export interface EquipmentSearchFilters {
  q: string;
  categoryId: number | null;
  from: string;
  to: string;
}
