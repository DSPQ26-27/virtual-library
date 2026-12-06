package com.biblioteca.backend.usuarios;

import java.util.List;

/** Cuerpo de POST /internal/usuarios/estado. */
public record IdsRequest(List<Long> ids) {}
