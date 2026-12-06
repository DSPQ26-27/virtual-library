package com.biblioteca.prestamos.prestamo;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDateTime;

/** Último estado pendiente de publicar a Catálogo por ejemplar (una fila por ejemplar). */
@Entity
@Table(name = "outbox_ejemplares")
public class EventoOutbox {
    @Id @Column(name = "ejemplar_id") private Long ejemplarId;
    @Column(name = "libro_id", nullable = false) private Long libroId;
    @Column(nullable = false, length = 20) private String estado;
    @Column(nullable = false) private long version;
    @Column(name = "creado_en", nullable = false) private LocalDateTime creadoEn;

    protected EventoOutbox() {}

    public EventoOutbox(EjemplarCirculacion copia) {
        ejemplarId = copia.getEjemplarId();
        actualizar(copia);
    }

    /** Sustituye el aviso pendiente por el estado más reciente de la copia. */
    public void actualizar(EjemplarCirculacion copia) {
        libroId = copia.getLibroId();
        estado = copia.getEstado();
        version = copia.getVersion();
        creadoEn = LocalDateTime.now();
    }

    public Long getEjemplarId() { return ejemplarId; }
    public Long getLibroId() { return libroId; }
    public String getEstado() { return estado; }
    public long getVersion() { return version; }
    public LocalDateTime getCreadoEn() { return creadoEn; }
}
