package com.biblioteca.prestamos.catalogo;

/** Un aviso del outbox para la réplica de Catálogo (PUT /internal/ejemplares/estado). */
public record AvisoEstado(long ejemplarId, String estado, long version) {}
