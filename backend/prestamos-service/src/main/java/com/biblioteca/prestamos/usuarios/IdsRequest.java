package com.biblioteca.prestamos.usuarios;

import java.util.List;

/** Cuerpo de POST /internal/usuarios/estado. */
public record IdsRequest(List<Long> ids) {}
