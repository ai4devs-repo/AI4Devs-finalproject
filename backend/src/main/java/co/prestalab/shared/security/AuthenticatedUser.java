package co.prestalab.shared.security;

/** Principal de una peticion autenticada: id de la cuenta y rol. Sin datos personales. */
public record AuthenticatedUser(Long id, Role role) {}
