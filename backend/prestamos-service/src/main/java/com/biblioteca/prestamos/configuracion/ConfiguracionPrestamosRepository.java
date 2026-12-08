package com.biblioteca.prestamos.configuracion;

import org.springframework.data.jpa.repository.JpaRepository;

/** Acceso a la fila única de configuración (id = 1). */
public interface ConfiguracionPrestamosRepository extends JpaRepository<ConfiguracionPrestamos, Short> {
}
