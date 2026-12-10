package com.biblioteca.prestamos.espera;

import jakarta.persistence.*;
import java.time.LocalDateTime;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** Solicitud de un estudiante para esperar un ejemplar de un libro (US10). */
@Entity
@Table(name = "solicitudes_espera")
public class SolicitudEspera {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** Id del libro en el servicio de Catálogo (sin clave foránea). */
    @Column(name = "libro_id", nullable = false)
    private Long libroId;

    /** Id del estudiante en el servicio de Usuarios (sin clave foránea). */
    @Column(name = "usuario_id", nullable = false)
    private Long usuarioId;

    @Column(name = "fecha_solicitud", nullable = false)
    private LocalDateTime fechaSolicitud = LocalDateTime.now();

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, length = 20)
    private EstadoSolicitudEspera estado = EstadoSolicitudEspera.PENDIENTE;

    protected SolicitudEspera() {}

    public SolicitudEspera(long libroId, long usuarioId) {
        this.libroId = libroId;
        this.usuarioId = usuarioId;
    }

    public Long getId() { return id; }
    public Long getLibroId() { return libroId; }
    public Long getUsuarioId() { return usuarioId; }
    public LocalDateTime getFechaSolicitud() { return fechaSolicitud; }
    public EstadoSolicitudEspera getEstado() { return estado; }

    /** La solicitud ha recibido una copia devuelta: pasa a ASIGNADA. */
    public void asignar() {
        estado = EstadoSolicitudEspera.ASIGNADA;
    }

    /** El estudiante la retira de la cola: pasa a CANCELADA. */
    public void cancelar() {
        estado = EstadoSolicitudEspera.CANCELADA;
    }

}
