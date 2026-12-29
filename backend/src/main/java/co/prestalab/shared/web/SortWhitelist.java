package co.prestalab.shared.web;

import co.prestalab.shared.exception.ValidationException;
import java.util.Set;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

/** Lista blanca de ordenacion por endpoint (ADR 0001, 4.2): una propiedad no permitida responde 400 VALIDATION_ERROR. */
public final class SortWhitelist {

    public static final String INVALID_SORT_MESSAGE = "La ordenación indicada no es válida";

    private SortWhitelist() {}

    /** Devuelve el mismo {@code pageable} si toda propiedad de orden esta permitida; si no, lanza la excepcion. */
    public static Pageable require(Pageable pageable, Set<String> allowedProperties) {
        for (Sort.Order order : pageable.getSort()) {
            if (!allowedProperties.contains(order.getProperty())) {
                throw new ValidationException("sort", INVALID_SORT_MESSAGE);
            }
        }
        return pageable;
    }
}
