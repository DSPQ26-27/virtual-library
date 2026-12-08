package com.biblioteca.prestamos.configuracion;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDateTime;

/**
 * Reglas de préstamo vigentes (US18): una sola fila (id = 1) en {@code configuracion_prestamos}.
 * Los valores solo cambian con {@link #actualizar}, que registra a la vez quién y cuándo los cambió.
 */
@Entity
@Table(name = "configuracion_prestamos")
public class ConfiguracionPrestamos {

    /** La tabla solo admite la fila 1: siempre hay una única configuración vigente. */
    public static final short ID = 1;

    @Id
    private Short id;

    @Column(name = "dias_prestamo", nullable = false)
    private int diasPrestamo;

    @Column(name = "max_prestamos_activos", nullable = false)
    private int maxPrestamosActivos;

    @Column(name = "max_renovaciones", nullable = false)
    private int maxRenovaciones;

    /** Id del administrador en el servicio de Usuarios; vacío en los valores iniciales de Flyway. */
    @Column(name = "actualizado_por_id")
    private Long actualizadoPorId;

    @Column(name = "actualizado_por_nombre", length = 150)
    private String actualizadoPorNombre;

    @Column(name = "actualizado_en", nullable = false)
    private LocalDateTime actualizadoEn;

    protected ConfiguracionPrestamos() {}

    /** Configuración sin autor, como la fila inicial que crea Flyway (se usa en las pruebas). */
    public ConfiguracionPrestamos(int diasPrestamo, int maxPrestamosActivos, int maxRenovaciones) {
        this.id = ID;
        this.diasPrestamo = diasPrestamo;
        this.maxPrestamosActivos = maxPrestamosActivos;
        this.maxRenovaciones = maxRenovaciones;
        this.actualizadoEn = LocalDateTime.now();
    }

    /** Cambia las tres reglas y deja registrado qué administrador lo hizo y cuándo. */
    public void actualizar(int diasPrestamo, int maxPrestamosActivos, int maxRenovaciones,
                           long administradorId, String administradorNombre) {
        this.diasPrestamo = diasPrestamo;
        this.maxPrestamosActivos = maxPrestamosActivos;
        this.maxRenovaciones = maxRenovaciones;
        this.actualizadoPorId = administradorId;
        this.actualizadoPorNombre = administradorNombre;
        this.actualizadoEn = LocalDateTime.now();
    }

    public int getDiasPrestamo() { return diasPrestamo; }
    public int getMaxPrestamosActivos() { return maxPrestamosActivos; }
    public int getMaxRenovaciones() { return maxRenovaciones; }
    public Long getActualizadoPorId() { return actualizadoPorId; }
    public String getActualizadoPorNombre() { return actualizadoPorNombre; }
    public LocalDateTime getActualizadoEn() { return actualizadoEn; }
}
