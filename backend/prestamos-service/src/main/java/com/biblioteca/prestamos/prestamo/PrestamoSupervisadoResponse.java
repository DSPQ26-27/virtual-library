package com.biblioteca.prestamos.prestamo;

import com.biblioteca.prestamos.usuarios.UsuarioResumen;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDateTime;

/** Fila de supervisión: los datos personales y el título se obtienen por API, nunca por joins remotos. */
public record PrestamoSupervisadoResponse(
    Long id,
    Long usuarioId,
    @Schema(description = "Nombre obtenido de Usuarios; null si no está disponible", nullable = true)
    String estudianteNombre,
    @Schema(description = "Correo obtenido de Usuarios; null si no está disponible", nullable = true)
    String estudianteEmail,
    Long libroId,
    @Schema(description = "Título obtenido de Catálogo; null si no está disponible", nullable = true)
    String titulo,
    Long ejemplarId,
    String ejemplarCodigo,
    LocalDateTime fechaPrestamo,
    LocalDateTime fechaVencimiento,
    @Schema(description = "Fecha de devolución; null mientras esté pendiente", nullable = true)
    LocalDateTime fechaDevolucion,
    EstadoSupervision estado
) {
    /** Proyección de la página local; puede salir de la transacción sin relaciones JPA pendientes. */
    public record Fila(Long id, Long usuarioId, Long libroId, Long ejemplarId, String ejemplarCodigo,
            LocalDateTime fechaPrestamo, LocalDateTime fechaVencimiento, LocalDateTime fechaDevolucion,
            EstadoPrestamo estado) {
        PrestamoSupervisadoResponse conDatos(UsuarioResumen usuario, String titulo, LocalDateTime ahora) {
            return new PrestamoSupervisadoResponse(id, usuarioId,
                usuario == null ? null : usuario.nombre(), usuario == null ? null : usuario.email(),
                libroId, titulo, ejemplarId, ejemplarCodigo == null ? "#" + ejemplarId : ejemplarCodigo,
                fechaPrestamo, fechaVencimiento, fechaDevolucion,
                EstadoSupervision.de(estado, fechaVencimiento, ahora));
        }
    }
}
