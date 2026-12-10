package com.biblioteca.catalogo;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Modifying;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Acceso a la tabla {@code ejemplares}: copias de cada libro y qué libros tienen alguna prestable. */
public interface EjemplarRepository extends JpaRepository<Ejemplar, Long> {

    List<Ejemplar> findByLibroIdOrderByIdAsc(Long libroId);

    /** Serializa edición y retirada para que una edición simultánea no reactive el ejemplar. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<Ejemplar> findByIdAndLibroId(Long id, Long libroId);

    Optional<Ejemplar> findByCodigo(String codigo);

    /** Libros con algún ejemplar activo y DISPONIBLE según la réplica del estado de circulación. */
    @Query("""
        SELECT DISTINCT e.libro.id FROM Ejemplar e
        WHERE e.libro.id IN :libroIds
          AND e.activo = true
          AND e.estado = com.biblioteca.catalogo.EstadoEjemplar.DISPONIBLE
        """)
    Set<Long> findLibrosConEjemplarPrestable(@Param("libroIds") Collection<Long> libroIds);

    /**
     * Réplica del estado que envía Préstamos (outbox): solo se aplica si la versión es más nueva que la
     * guardada, así que los reintentos y los avisos desordenados no cambian nada. Devuelve 0 o 1.
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
        UPDATE Ejemplar e SET e.estado = :estado, e.versionCirculacion = :version
        WHERE e.id = :id AND e.versionCirculacion < :version
        """)
    int aplicarEstadoSiEsMasNuevo(@Param("id") Long id, @Param("estado") EstadoEjemplar estado,
                                  @Param("version") long version);

}
