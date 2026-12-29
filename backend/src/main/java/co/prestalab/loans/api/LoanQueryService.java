package co.prestalab.loans.api;

import java.util.Collection;
import java.util.Map;

/** Lecturas de prestamos que otros modulos necesitan (ADR 0001, 1.4). La implementa {@code loans}. */
public interface LoanQueryService {

    /**
     * Datos de presentacion de los prestamos indicados para sus alertas, en un numero constante de consultas (sin N+1):
     * prestamos, items, nombres de equipos y de titulares. Los ids inexistentes no aparecen en el resultado.
     */
    Map<Long, LoanNotificationView> findNotificationViews(Collection<Long> loanIds);
}
