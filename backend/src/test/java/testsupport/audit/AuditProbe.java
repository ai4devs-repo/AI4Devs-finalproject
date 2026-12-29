package testsupport.audit;

import co.prestalab.shared.entity.BaseEntity;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

/** Entidad de prueba (fuera de co.prestalab para que ningun otro contexto la escanee). */
@Entity
@Table(name = "audit_probe")
public class AuditProbe extends BaseEntity {}
