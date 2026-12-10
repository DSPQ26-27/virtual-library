package com.biblioteca.prestamos.prestamo;

import com.biblioteca.prestamos.estadistica.LibrosMasPrestadosResponse;
import com.biblioteca.prestamos.estadistica.ResumenEstadisticasResponse;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Acceso a la tabla {@code prestamos}: búsquedas, recuentos y consultas de supervisión y estadísticas. */
public interface PrestamoRepository extends JpaRepository<Prestamo, Long> {

    /** US16: ambos contadores usan el mismo instante, sin cargar los préstamos. */
    @Query("""
        SELECT new com.biblioteca.prestamos.estadistica.ResumenEstadisticasResponse(
            COUNT(CASE WHEN p.fechaVencimiento > :ahora THEN 1 ELSE NULL END),
            COUNT(CASE WHEN p.fechaVencimiento <= :ahora THEN 1 ELSE NULL END))
        FROM Prestamo p WHERE p.estado = com.biblioteca.prestamos.prestamo.EstadoPrestamo.ACTIVO
        """)
    ResumenEstadisticasResponse resumenEstadisticas(@Param("ahora") LocalDateTime ahora);

    /** Histórico agrupado por libro, con límite aplicado en SQL y desempate estable por id. */
    @Query("""
        SELECT new com.biblioteca.prestamos.estadistica.LibrosMasPrestadosResponse$Fila(e.libroId, COUNT(p))
        FROM Prestamo p JOIN p.ejemplar e
        WHERE p.estado <> com.biblioteca.prestamos.prestamo.EstadoPrestamo.CANCELADO
        GROUP BY e.libroId ORDER BY COUNT(p) DESC, e.libroId ASC
        """)
    List<LibrosMasPrestadosResponse.Fila> librosMasPrestados(Pageable limite);

    @Query("""
        SELECT p FROM Prestamo p JOIN FETCH p.ejemplar
        WHERE p.estado = com.biblioteca.prestamos.prestamo.EstadoPrestamo.ACTIVO
          AND p.fechaVencimiento > :ahora AND p.fechaVencimiento <= :hasta
        """)
    List<Prestamo> proximosAVencer(@Param("ahora") LocalDateTime ahora, @Param("hasta") LocalDateTime hasta);

    /** US13: filtra y pagina en SQL; no carga entidades ni consulta tablas de otros servicios. */
    @Query(value = """
        SELECT new com.biblioteca.prestamos.prestamo.PrestamoSupervisadoResponse$Fila(
            p.id, p.usuarioId, e.libroId, e.ejemplarId, e.codigo,
            p.fechaPrestamo, p.fechaVencimiento, p.fechaDevolucion, p.estado)
        FROM Prestamo p JOIN p.ejemplar e
        WHERE p.estado <> com.biblioteca.prestamos.prestamo.EstadoPrestamo.CANCELADO
          AND (:estado IS NULL
            OR (:estado = 'ACTIVO' AND p.estado = com.biblioteca.prestamos.prestamo.EstadoPrestamo.ACTIVO
                AND p.fechaVencimiento > :ahora)
            OR (:estado = 'VENCIDO' AND p.estado = com.biblioteca.prestamos.prestamo.EstadoPrestamo.ACTIVO
                AND p.fechaVencimiento <= :ahora)
            OR (:estado = 'DEVUELTO' AND p.estado = com.biblioteca.prestamos.prestamo.EstadoPrestamo.DEVUELTO))
        """, countQuery = """
        SELECT COUNT(p) FROM Prestamo p
        WHERE p.estado <> com.biblioteca.prestamos.prestamo.EstadoPrestamo.CANCELADO
          AND (:estado IS NULL
            OR (:estado = 'ACTIVO' AND p.estado = com.biblioteca.prestamos.prestamo.EstadoPrestamo.ACTIVO
                AND p.fechaVencimiento > :ahora)
            OR (:estado = 'VENCIDO' AND p.estado = com.biblioteca.prestamos.prestamo.EstadoPrestamo.ACTIVO
                AND p.fechaVencimiento <= :ahora)
            OR (:estado = 'DEVUELTO' AND p.estado = com.biblioteca.prestamos.prestamo.EstadoPrestamo.DEVUELTO))
        """)
    Page<PrestamoSupervisadoResponse.Fila> supervisar(@Param("estado") String estado,
        @Param("ahora") LocalDateTime ahora, Pageable pageable);

    /** Préstamos de un usuario en una sola consulta; los títulos se piden después a Catálogo. */
    @Query("""
        SELECT new com.biblioteca.prestamos.prestamo.PrestamoListadoResponse$Fila(
            p.id, e.libroId, p.fechaPrestamo, p.fechaVencimiento, p.fechaDevolucion, p.estado, p.numeroRenovaciones)
        FROM Prestamo p JOIN p.ejemplar e
        WHERE p.usuarioId = :usuarioId
        """)
    List<PrestamoListadoResponse.Fila> listarPropios(@Param("usuarioId") Long usuarioId);

    /** Para devolver o renovar, con el bloqueo global ya tomado. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT p FROM Prestamo p WHERE p.id = :id AND p.usuarioId = :usuarioId")
    Optional<Prestamo> findPropioParaActualizar(@Param("id") Long id, @Param("usuarioId") Long usuarioId);

    @Query("SELECT COUNT(p) > 0 FROM Prestamo p WHERE p.ejemplar.ejemplarId = :ejemplarId AND p.estado = com.biblioteca.prestamos.prestamo.EstadoPrestamo.ACTIVO")
    boolean tienePrestamoActivo(@Param("ejemplarId") Long ejemplarId);

    /** Préstamos de un usuario en un estado; con ACTIVO se comprueba el límite de 5 (US07). */
    long countByUsuarioIdAndEstado(Long usuarioId, EstadoPrestamo estado);

    boolean existsByUsuarioIdAndEstadoAndFechaVencimientoBefore(
        Long usuarioId, EstadoPrestamo estado, LocalDateTime fecha);

    /** Bloqueo por retraso (US12): algún préstamo activo ya vencido. */
    default boolean tienePrestamosVencidos(Long usuarioId) {
        return existsByUsuarioIdAndEstadoAndFechaVencimientoBefore(
            usuarioId, EstadoPrestamo.ACTIVO, LocalDateTime.now());
    }
}
