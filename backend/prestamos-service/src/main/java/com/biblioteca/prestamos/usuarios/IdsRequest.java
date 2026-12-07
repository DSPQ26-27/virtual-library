package com.biblioteca.prestamos.usuarios;

import java.util.List;

/** Cuerpo de las consultas por lote de estado y resumen de Usuarios. */
public record IdsRequest(List<Long> ids) {}
