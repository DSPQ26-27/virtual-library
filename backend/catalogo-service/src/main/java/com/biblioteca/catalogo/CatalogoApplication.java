package com.biblioteca.catalogo;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/** Microservicio de Catálogo: libros, ejemplares, búsqueda, categorías e importación por lotes. */
@SpringBootApplication
public class CatalogoApplication {

    /** Arranca el servicio de Catálogo (puerto 8082). */
    public static void main(String[] args) {
        SpringApplication.run(CatalogoApplication.class, args);
    }
}
