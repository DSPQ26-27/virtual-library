package com.biblioteca.prestamos.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Activa la publicación periódica del outbox (OutboxPublicador). Las pruebas la desactivan con
 * {@code outbox.publicacion-automatica=false} y llaman a {@code publicar()} cuando lo necesitan.
 */
@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "outbox.publicacion-automatica", havingValue = "true", matchIfMissing = true)
public class PublicacionOutboxConfig {
}
