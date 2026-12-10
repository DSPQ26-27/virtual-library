package com.biblioteca.prestamos.estadistica;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

/** Respuesta del ranking de libros más prestados. */
public record LibrosMasPrestadosResponse(
    List<Libro> libros,
    @Schema(description = "Falta algún título o Catálogo no ha respondido; los recuentos se conservan")
    boolean datosIncompletos
) {
    public record Libro(Long libroId,
        @Schema(description = "Título obtenido por API de Catálogo; null si no está disponible", nullable = true)
        String titulo,
        @Schema(description = "Número histórico de préstamos no cancelados; renovar no añade otro préstamo", minimum = "1")
        long totalPrestamos) {}

    /** Resultado agregado local, sin entidades ni dependencias de Catálogo. */
    public record Fila(Long libroId, long totalPrestamos) {}
}
