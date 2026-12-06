package com.biblioteca.importacion.catalogo;

import java.util.List;

/** Un libro del lote para Catálogo (POST /internal/importacion/lotes), con los nombres de sus materias. */
public record LibroImportado(String isbn, String titulo, String autor, String editorial, String categoria,
        Integer anioPublicacion, String descripcion, String portadaUrl, String openlibraryKey,
        String openlibraryWorkKey, List<String> materias) {}
