package com.biblioteca.catalogo.interno;

/** Datos mínimos de un libro para otros servicios (títulos en «Mis préstamos» y en la lista de espera). */
public record LibroResumen(Long id, String titulo, String autor, String isbn, boolean retirado) {}
