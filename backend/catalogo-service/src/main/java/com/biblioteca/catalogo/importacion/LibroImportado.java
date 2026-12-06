package com.biblioteca.catalogo.importacion;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;

/**
 * Un libro del lote de importación (columnas del CSV de Open Library) con los nombres de sus materias.
 * Mismas longitudes que la tabla libros; isbn y openlibraryKey identifican el libro (upsert idempotente).
 */
public record LibroImportado(
    @NotBlank @Size(max = 17) String isbn,
    @NotBlank @Size(max = 255) String titulo,
    @NotBlank @Size(max = 255) String autor,
    @Size(max = 150) String editorial,
    @Size(max = 100) String categoria,
    Integer anioPublicacion,
    String descripcion,
    @Size(max = 1000) String portadaUrl,
    @NotBlank @Size(max = 50) String openlibraryKey,
    @Size(max = 50) String openlibraryWorkKey,
    @NotNull @Size(max = 200) List<@NotBlank @Size(max = 300) String> materias) {
}
