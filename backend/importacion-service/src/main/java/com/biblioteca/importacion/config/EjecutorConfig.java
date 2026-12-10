package com.biblioteca.importacion.config;

import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Un solo hilo para las importaciones: se ejecutan de una en una y fuera de la petición HTTP.
 * Con {@code importacion.en-segundo-plano=false} (solo pruebas) se ejecutan en el hilo que las lanza.
 */
@Configuration
public class EjecutorConfig {

    /** Ejecutor de un solo hilo para las importaciones (en las pruebas, en el mismo hilo). */
    @Bean(name = "importacionEjecutor")
    public Executor importacionEjecutor(@Value("${importacion.en-segundo-plano:true}") boolean enSegundoPlano) {
        if (!enSegundoPlano) return Runnable::run;
        return Executors.newSingleThreadExecutor(tarea -> {
            Thread hilo = new Thread(tarea, "importacion");
            hilo.setDaemon(true);
            return hilo;
        });
    }
}
