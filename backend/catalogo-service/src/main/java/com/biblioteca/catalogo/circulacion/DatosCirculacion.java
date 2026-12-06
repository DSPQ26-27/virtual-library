package com.biblioteca.catalogo.circulacion;

/**
 * Cuerpo de PUT /internal/ejemplares/{id}. {@code estado} (opcional) es el estado que fija el
 * bibliotecario a mano; {@code codigo} se guarda en circulación para mostrarlo en los préstamos.
 */
public record DatosCirculacion(long libroId, boolean activo, String estado, String codigo) {}
