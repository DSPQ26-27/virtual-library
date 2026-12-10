package com.biblioteca.prestamos.config;

import com.biblioteca.prestamos.prestamo.OutboxPublicador;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * Activa la publicación periódica del outbox (OutboxPublicador). Las pruebas la desactivan con
 * {@code outbox.publicacion-automatica=false} y llaman a {@code publicar()} cuando lo necesitan.
 */
@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "outbox.publicacion-automatica", havingValue = "true", matchIfMissing = true)
public class PublicacionOutboxConfig {
    private final OutboxPublicador publicador;
    public PublicacionOutboxConfig(OutboxPublicador publicador) { this.publicador = publicador; }

    // El trabajo vive en la configuración condicional: activar otro planificador no reactiva el outbox.
    /** Cada pocos segundos envía a Catálogo los cambios de estado pendientes del outbox. */
    @Scheduled(fixedDelayString = "${outbox.intervalo:3s}", initialDelayString = "${outbox.retraso-inicial:5s}")
    public void publicar() { publicador.publicarProgramado(); }
}
