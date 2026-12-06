
package com.biblioteca.catalogo;

public record LibroResponse(
    Long id,
    String titulo,
    String autor,
    boolean disponible
) {}
