package com.biblioteca.prestamos.catalogo;

import java.util.List;

/** Cuerpo {"ids": [...]} de POST /internal/libros/resumen. */
public record IdsLibros(List<Long> ids) {}
