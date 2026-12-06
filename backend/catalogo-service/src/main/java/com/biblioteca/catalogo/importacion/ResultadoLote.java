package com.biblioteca.catalogo.importacion;

/** Resultado de un lote: libros nuevos, libros que ya existían (no se modifican), materias y relaciones nuevas. */
public record ResultadoLote(int insertados, int existentes, int materiasNuevas, int relacionesNuevas) {}
