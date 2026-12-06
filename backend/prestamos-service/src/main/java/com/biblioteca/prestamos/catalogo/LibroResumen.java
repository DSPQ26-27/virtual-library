package com.biblioteca.prestamos.catalogo;

/** Datos mínimos de un libro que da Catálogo (GET/POST /internal/libros/.../resumen). */
public record LibroResumen(Long id, String titulo, String autor, String isbn, boolean retirado) {}
