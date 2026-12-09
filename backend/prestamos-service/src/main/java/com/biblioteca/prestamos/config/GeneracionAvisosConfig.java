package com.biblioteca.prestamos.config;

import com.biblioteca.prestamos.aviso.AvisoService;
import java.time.LocalDateTime;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "avisos.vencimientos-automaticos", havingValue = "true", matchIfMissing = true)
public class GeneracionAvisosConfig {
    private final AvisoService avisos;
    public GeneracionAvisosConfig(AvisoService avisos) { this.avisos = avisos; }

    @Scheduled(fixedDelayString = "${avisos.intervalo:1h}", initialDelayString = "${avisos.retraso-inicial:5s}")
    public void generar() { avisos.generarVencimientos(LocalDateTime.now()); }
}
