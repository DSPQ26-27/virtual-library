package com.biblioteca.prestamos.prestamo;

import java.util.List;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Acceso a la tabla del outbox (avisos pendientes de enviar a Catálogo). */
public interface EventoOutboxRepository extends JpaRepository<EventoOutbox, Long> {

    @Query("SELECT e FROM EventoOutbox e ORDER BY e.creadoEn, e.ejemplarId")
    List<EventoOutbox> findPendientes(Pageable lote);

    /** Borra el aviso enviado solo si no lo ha sustituido otro más reciente mientras tanto. */
    @Modifying
    @Query("DELETE FROM EventoOutbox e WHERE e.ejemplarId = :ejemplarId AND e.version = :version")
    int borrarEnviado(@Param("ejemplarId") Long ejemplarId, @Param("version") long version);
}
