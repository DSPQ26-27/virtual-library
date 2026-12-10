package com.biblioteca.prestamos.config;

import com.biblioteca.prestamos.aviso.AvisoService;
import com.biblioteca.prestamos.prestamo.OutboxPublicador;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class PlanificadoresIntegrationTests {
    @ParameterizedTest @ValueSource(booleans = {true, false})
    void avisosYOutboxSeActivanIndependientemente(boolean activarAvisos) {
        var avisos = mock(AvisoService.class); var outbox = mock(OutboxPublicador.class);
        new ApplicationContextRunner().withUserConfiguration(GeneracionAvisosConfig.class, PublicacionOutboxConfig.class)
            .withBean(AvisoService.class, () -> avisos).withBean(OutboxPublicador.class, () -> outbox)
            .withPropertyValues("avisos.vencimientos-automaticos=" + activarAvisos, "outbox.publicacion-automatica=" + !activarAvisos,
                "avisos.intervalo=20ms", "avisos.retraso-inicial=0ms", "outbox.intervalo=20ms", "outbox.retraso-inicial=0ms")
            .run(contexto -> {
                assertNull(contexto.getStartupFailure());
                if (activarAvisos) {
                    verify(avisos, timeout(3000).atLeast(2)).generarVencimientos(any());
                    verifyNoInteractions(outbox);
                } else {
                    verify(outbox, timeout(3000).atLeast(2)).publicarProgramado();
                    verifyNoInteractions(avisos);
                }
            });
    }
}
