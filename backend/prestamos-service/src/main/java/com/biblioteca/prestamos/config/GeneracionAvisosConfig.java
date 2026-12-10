package com.biblioteca.prestamos.config;

import com.biblioteca.prestamos.aviso.AvisoService;
import java.time.LocalDateTime;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * Tarea programada de avisos (US15): cada cierto tiempo (por defecto, cada hora) crea los avisos de
 * vencimiento próximo. Se desactiva con {@code avisos.vencimientos-automaticos=false} (pruebas).
 */
@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "avisos.vencimientos-automaticos", havingValue = "true", matchIfMissing = true)
public class GeneracionAvisosConfig {
    private final AvisoService avisos;
    public GeneracionAvisosConfig(AvisoService avisos) { this.avisos = avisos; }

    /** Crea los avisos de los préstamos que vencen en los próximos tres días. */
    @Scheduled(fixedDelayString = "${avisos.intervalo:1h}", initialDelayString = "${avisos.retraso-inicial:5s}")
    public void generar() { avisos.generarVencimientos(LocalDateTime.now()); }
}
