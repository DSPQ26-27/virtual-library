package com.biblioteca.catalogo;

/**
 * Libro del listado del catálogo. categoria y portadaUrl (pueden ser null) permiten
 * al frontend dibujar la portada de cada libro sin pedir su ficha; son campos añadidos,
 * así que los clientes que no los usan no cambian.
 */
public record LibroResponse(
    Long id,
    String titulo,
    String autor,
    boolean disponible,
    String categoria,
    String portadaUrl
) {}
