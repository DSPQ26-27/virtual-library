package com.biblioteca.catalogo.circulacion;

/** Estado de la copia en circulación tras el cambio, para actualizar la réplica sin esperar al outbox. */
public record EstadoCirculacion(long ejemplarId, long libroId, boolean activo, String estado, long version) {}
