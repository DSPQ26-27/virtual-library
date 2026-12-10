package com.biblioteca.importacion;

import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

/** Acceso a la tabla de importaciones. */
public interface ImportacionRepository extends JpaRepository<Importacion, Long> {

    boolean existsByEstadoIn(Collection<EstadoImportacion> estados);

    List<Importacion> findByEstadoIn(Collection<EstadoImportacion> estados);

    List<Importacion> findTop20ByOrderByIdDesc();
}
