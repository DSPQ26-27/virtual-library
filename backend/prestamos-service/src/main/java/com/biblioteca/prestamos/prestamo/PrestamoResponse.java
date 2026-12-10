package com.biblioteca.prestamos.prestamo;

import java.time.LocalDateTime;

/**
 * Datos del préstamo creado, para mostrar la confirmación y el vencimiento. {@code titulo} viene de
 * Catálogo: si no responde, es null y {@code datosIncompletos} es true (el préstamo ya está hecho).
 */
public record PrestamoResponse(
    Long id,
    Long libroId,
    String titulo,
    String ejemplarCodigo,
    LocalDateTime fechaPrestamo,
    LocalDateTime fechaVencimiento,
    EstadoPrestamo estado,
    boolean datosIncompletos
) {
    /** Construye la respuesta; el código de la copia es {@code #id} si Catálogo no lo ha enviado. */
    public static PrestamoResponse from(Prestamo prestamo, String titulo) {
        var copia = prestamo.getEjemplar();
        String codigo = copia.getCodigo() != null ? copia.getCodigo() : "#" + copia.getEjemplarId();
        return new PrestamoResponse(prestamo.getId(), copia.getLibroId(), titulo, codigo,
            prestamo.getFechaPrestamo(), prestamo.getFechaVencimiento(), prestamo.getEstado(), titulo == null);
    }
}
