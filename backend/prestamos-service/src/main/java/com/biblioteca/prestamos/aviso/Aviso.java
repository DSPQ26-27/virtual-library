package com.biblioteca.prestamos.aviso;

import com.biblioteca.prestamos.prestamo.Prestamo;
import jakarta.persistence.*;
import java.time.LocalDateTime;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * Aviso para un estudiante sobre uno de sus préstamos (US15): préstamo realizado, vencimiento
 * próximo, devolución o reserva disponible. La clave del evento es única, así que el mismo aviso
 * no se crea dos veces.
 */
@Entity
@Table(name = "avisos")
public class Aviso {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "destinatario_id", nullable = false)
    private Long destinatarioId;
    @Column(name = "prestamo_id", nullable = false)
    private Long prestamoId;
    @Enumerated(EnumType.STRING) @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, length = 30)
    private TipoAviso tipo;
    @Column(nullable = false, length = 500)
    private String mensaje;
    @Column(nullable = false)
    private LocalDateTime fecha;
    @Column(nullable = false)
    private boolean leido;
    @Column(name = "clave_evento", nullable = false, unique = true, length = 100)
    private String claveEvento;

    protected Aviso() {}

    Aviso(Prestamo prestamo, TipoAviso tipo, String mensaje, LocalDateTime fecha) {
        this.destinatarioId = prestamo.getUsuarioId();
        this.prestamoId = prestamo.getId();
        this.tipo = tipo;
        this.mensaje = mensaje;
        this.fecha = fecha;
        // Una renovación abre un nuevo vencimiento; la precisión del TIMESTAMP no afecta a la clave.
        this.claveEvento = tipo + ":" + prestamoId + (tipo == TipoAviso.VENCIMIENTO_PROXIMO
            ? ":" + prestamo.getNumeroRenovaciones() : "");
    }

    public Long getId() { return id; }
    public Long getDestinatarioId() { return destinatarioId; }
    public Long getPrestamoId() { return prestamoId; }
    public TipoAviso getTipo() { return tipo; }
    public String getMensaje() { return mensaje; }
    public LocalDateTime getFecha() { return fecha; }
    public boolean isLeido() { return leido; }
    public String getClaveEvento() { return claveEvento; }
    /** Marca el aviso como leído (repetirlo no cambia nada). */
    public void marcarLeido() { leido = true; }
}
