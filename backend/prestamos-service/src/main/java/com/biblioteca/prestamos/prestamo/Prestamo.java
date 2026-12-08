package com.biblioteca.prestamos.prestamo;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.LocalDateTime;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * Préstamo de una copia. La copia es su fila de circulación (FK local {@code prestamos.ejemplar_id ->
 * ejemplares_circulacion}); el libro y el usuario son ids de otros servicios, sin clave foránea.
 */
@Entity
@Table(name = "prestamos")
public class Prestamo {

    /** Duración de la configuración inicial (US07). El servicio usa la configuración vigente (US18). */
    public static final int DIAS_PRESTAMO_INICIAL = 30;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "ejemplar_id", nullable = false)
    private EjemplarCirculacion ejemplar;

    /** Id del estudiante en el servicio de Usuarios: sin clave foránea, la tabla no es de este servicio. */
    @Column(name = "usuario_id", nullable = false)
    private Long usuarioId;

    @Column(name = "fecha_prestamo", nullable = false)
    private LocalDateTime fechaPrestamo;

    @Column(name = "fecha_devolucion")
    private LocalDateTime fechaDevolucion;

    @Column(name = "fecha_vencimiento", nullable = false)
    private LocalDateTime fechaVencimiento;

    @Column(name = "numero_renovaciones", nullable = false)
    private int numeroRenovaciones = 0;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR) // la columna es VARCHAR, no un tipo ENUM de la base de datos
    @Column(nullable = false, length = 20)
    private EstadoPrestamo estado = EstadoPrestamo.ACTIVO;

    protected Prestamo() {}

    /**
     * Préstamo con la duración inicial de 30 días. Solo para pruebas y datos de ejemplo:
     * PrestamoService usa siempre la duración de la configuración vigente.
     */
    public Prestamo(EjemplarCirculacion ejemplar, long usuarioId) {
        this(ejemplar, usuarioId, DIAS_PRESTAMO_INICIAL);
    }

    /** Préstamo que vence a los {@code diasPrestamo} días; la fecha queda guardada aunque cambie la configuración. */
    public Prestamo(EjemplarCirculacion ejemplar, long usuarioId, int diasPrestamo) {
        this.ejemplar = ejemplar;
        this.usuarioId = usuarioId;
        this.fechaPrestamo = LocalDateTime.now();
        this.fechaVencimiento = fechaPrestamo.plusDays(diasPrestamo);
        this.estado = EstadoPrestamo.ACTIVO;
    }

    public Long getId() { return id; }
    public EjemplarCirculacion getEjemplar() { return ejemplar; }
    public Long getUsuarioId() { return usuarioId; }
    public LocalDateTime getFechaPrestamo() { return fechaPrestamo; }
    public LocalDateTime getFechaDevolucion() { return fechaDevolucion; }
    public LocalDateTime getFechaVencimiento() { return fechaVencimiento; }
    public int getNumeroRenovaciones() { return numeroRenovaciones; }
    public EstadoPrestamo getEstado() { return estado; }
    public boolean isActivo() { return estado == EstadoPrestamo.ACTIVO; }

    /**
     * Amplía el vencimiento con la duración vigente ({@code diasPrestamo}). El servicio comprueba las
     * condiciones antes de renovar, dentro de la transacción.
     */
    public void renovar(int diasPrestamo) {
        fechaVencimiento = fechaVencimiento.plusDays(diasPrestamo);
        numeroRenovaciones++;
    }

    /** Cierra el préstamo; si ya estaba devuelto no cambia nada. */
    public void devolver() {
        if (estado == EstadoPrestamo.ACTIVO) {
            fechaDevolucion = LocalDateTime.now();
            estado = EstadoPrestamo.DEVUELTO;
        }
    }
}
