package com.biblioteca.importacion.config;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class EjecutorConfigUnitTests {
    @Test
    void sinSegundoPlanoEjecutaEnElHiloQueSolicitaLaImportacion() {
        Thread solicitante = Thread.currentThread();
        new EjecutorConfig().importacionEjecutor(false)
            .execute(() -> assertSame(solicitante, Thread.currentThread()));
    }

    @Test
    void segundoPlanoUsaUnUnicoHiloYConservaElOrdenDeLasTareas() throws Exception {
        var ejecutor = (ExecutorService) new EjecutorConfig().importacionEjecutor(true);
        try {
            var primera = ejecutor.submit(Thread::currentThread);
            var segunda = ejecutor.submit(Thread::currentThread);
            Thread hilo = primera.get(5, TimeUnit.SECONDS);
            assertNotSame(Thread.currentThread(), hilo);
            assertSame(hilo, segunda.get(5, TimeUnit.SECONDS));
            assertEquals("importacion", hilo.getName());
            assertTrue(hilo.isDaemon());
        } finally {
            ejecutor.shutdownNow();
            assertTrue(ejecutor.awaitTermination(5, TimeUnit.SECONDS));
        }
    }
}
