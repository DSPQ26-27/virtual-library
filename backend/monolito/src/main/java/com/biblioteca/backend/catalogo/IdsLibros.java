package com.biblioteca.backend.catalogo;

import java.util.List;

/** Cuerpo {"ids": [...]} de POST /internal/libros/resumen. */
public record IdsLibros(List<Long> ids) {}
