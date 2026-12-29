/** Resultado de dar de baja un equipo (DELETE /api/equipment/{id}). */
export interface EquipmentRetirementResponse {
  id: number;
  /** Solicitudes pendientes que se rechazaron por la baja. */
  rejectedLoanIds: number[];
}
