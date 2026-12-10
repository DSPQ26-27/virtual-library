package com.biblioteca.prestamos.espera;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.Query;

/**
 * Acceso a la tabla {@code solicitudes_espera}. También da el bloqueo global
 * ({@code coordinacion_prestamos}) que ordena préstamos, devoluciones y la cola FIFO.
 */
public interface SolicitudEsperaRepository extends JpaRepository<SolicitudEspera, Long> {
    /** Primer bloqueo de cada operación. Se libera al finalizar la transacción. */
    @Query(value = "SELECT id FROM coordinacion_prestamos WHERE id = 1 FOR UPDATE", nativeQuery = true)
    List<Integer> bloquearOperaciones();

    Optional<SolicitudEspera> findByIdAndUsuarioId(Long id, Long usuarioId);

    boolean existsByLibroIdAndEstado(Long libroId, EstadoSolicitudEspera estado);

    boolean existsByLibroIdAndUsuarioIdAndEstado(
            Long libroId,
            Long usuarioId,
            EstadoSolicitudEspera estado);

    List<SolicitudEspera> findByUsuarioIdOrderByFechaSolicitudAscIdAsc(Long usuarioId);

    List<SolicitudEspera> findByLibroIdAndEstadoOrderByFechaSolicitudAscIdAsc(
            Long libroId, EstadoSolicitudEspera estado);
}
