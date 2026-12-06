package com.biblioteca.importacion.catalogo;

import java.util.List;

/** Cuerpo {"libros": [...]} de POST /internal/importacion/lotes. */
public record LoteImportacion(List<LibroImportado> libros) {}
