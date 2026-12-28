package co.prestalab.catalog.api;

/**
 * Categoria para presentacion (id y nombre). Es el registro inmutable que guarda la cache {@code categories}
 * (ADR 0001, 4.1): nunca una entidad JPA ni datos que participen en una decision.
 */
public record CategoryView(Long id, String name) {}
