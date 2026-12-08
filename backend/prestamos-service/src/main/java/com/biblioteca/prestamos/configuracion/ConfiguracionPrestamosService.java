package com.biblioteca.prestamos.configuracion;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Consulta y cambio de las reglas de préstamo vigentes (US18). */
@Service
public class ConfiguracionPrestamosService {

    private static final Logger LOG = LoggerFactory.getLogger(ConfiguracionPrestamosService.class);

    private final ConfiguracionPrestamosRepository configuraciones;

    public ConfiguracionPrestamosService(ConfiguracionPrestamosRepository configuraciones) {
        this.configuraciones = configuraciones;
    }

    /** Configuración vigente. Si faltara la fila sería un error de instalación: la crea la migración V3. */
    @Transactional(readOnly = true)
    public ConfiguracionPrestamos vigente() {
        return cargar();
    }

    /**
     * Cambia las reglas y registra quién y cuándo. Los valores ya llegan validados por la API
     * (y la tabla los vuelve a comprobar con sus CHECK).
     */
    @Transactional
    public ConfiguracionPrestamos actualizar(int diasPrestamo, int maxPrestamosActivos, int maxRenovaciones,
                                             long administradorId, String administradorNombre) {
        ConfiguracionPrestamos configuracion = cargar();
        String antes = resumen(configuracion);
        configuracion.actualizar(diasPrestamo, maxPrestamosActivos, maxRenovaciones,
            administradorId, administradorNombre);
        ConfiguracionPrestamos guardada = configuraciones.save(configuracion);
        LOG.info("Configuración de préstamos cambiada por {} (id {}): {} -> {}",
            administradorNombre, administradorId, antes, resumen(guardada));
        return guardada;
    }

    private ConfiguracionPrestamos cargar() {
        return configuraciones.findById(ConfiguracionPrestamos.ID)
            .orElseThrow(() -> new IllegalStateException(
                "No existe la configuración de préstamos: falta la migración V3__crear_configuracion_prestamos"));
    }

    private static String resumen(ConfiguracionPrestamos c) {
        return c.getDiasPrestamo() + " días, " + c.getMaxPrestamosActivos() + " préstamos, "
            + c.getMaxRenovaciones() + " renovaciones";
    }
}
