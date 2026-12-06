package com.biblioteca.importacion.catalogo;

/** Respuesta de Catálogo a un lote. */
public record ResultadoLote(int insertados, int existentes, int materiasNuevas, int relacionesNuevas) {}
