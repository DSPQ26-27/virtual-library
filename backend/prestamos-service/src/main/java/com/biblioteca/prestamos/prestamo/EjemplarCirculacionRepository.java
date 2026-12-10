package com.biblioteca.prestamos.prestamo;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Acceso a {@code ejemplares_circulacion}: qué copias existen y cuáles están libres. */
public interface EjemplarCirculacionRepository extends JpaRepository<EjemplarCirculacion, Long> {

    /**
     * Copias que se pueden prestar ahora, la más antigua primero. El NOT EXISTS es una segunda
     * comprobación: con el bloqueo global, una copia con préstamo activo ya está PRESTADO.
     */
    @Query("""
        SELECT e FROM EjemplarCirculacion e
        WHERE e.libroId = :libroId AND e.activo = true AND e.libroRetirado = false
          AND e.estado = 'DISPONIBLE'
          AND NOT EXISTS (SELECT p.id FROM Prestamo p
              WHERE p.ejemplar = e AND p.estado = com.biblioteca.prestamos.prestamo.EstadoPrestamo.ACTIVO)
        ORDER BY e.ejemplarId
        """)
    List<EjemplarCirculacion> findLibres(@Param("libroId") Long libroId);

    default boolean hayLibres(Long libroId) {
        return !findLibres(libroId).isEmpty();
    }

    boolean existsByLibroId(Long libroId);

    boolean existsByLibroIdAndLibroRetiradoTrue(Long libroId);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("UPDATE EjemplarCirculacion e SET e.libroRetirado = true WHERE e.libroId = :libroId")
    int marcarLibroRetirado(@Param("libroId") Long libroId);
}
