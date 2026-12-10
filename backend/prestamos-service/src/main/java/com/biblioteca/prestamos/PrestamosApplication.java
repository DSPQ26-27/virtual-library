package com.biblioteca.prestamos;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Microservicio de Préstamos (puerto 8083): préstamos, devoluciones, renovaciones, lista de espera
 * con asignación FIFO, avisos, estadísticas y reglas de préstamo configurables.
 * Es la fuente de verdad de la circulación de los ejemplares y avisa a Catálogo con el outbox.
 */
@SpringBootApplication
public class PrestamosApplication {

	public static void main(String[] args) {
		SpringApplication.run(PrestamosApplication.class, args);
	}

}
