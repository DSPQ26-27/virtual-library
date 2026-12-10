package com.biblioteca.prestamos.aviso;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Acceso a la tabla {@code avisos}. */
public interface AvisoRepository extends JpaRepository<Aviso, Long> {
    boolean existsByClaveEvento(String claveEvento);

    List<Aviso> findByDestinatarioIdOrderByFechaDescIdDesc(Long destinatarioId);
    Optional<Aviso> findByIdAndDestinatarioId(Long id, Long destinatarioId);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("UPDATE Aviso a SET a.leido = true WHERE a.destinatarioId = :destinatarioId AND a.leido = false")
    int marcarTodosLeidos(@Param("destinatarioId") Long destinatarioId);
}
