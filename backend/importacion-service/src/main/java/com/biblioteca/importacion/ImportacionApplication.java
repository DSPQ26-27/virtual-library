package com.biblioteca.importacion;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/** Microservicio de Importación: carga del catálogo de Open Library (CSV) en Catálogo por lotes. */
@SpringBootApplication
public class ImportacionApplication {

    /** Arranca el servicio de Importación (puerto 8084). */
    public static void main(String[] args) {
        SpringApplication.run(ImportacionApplication.class, args);
    }
}
