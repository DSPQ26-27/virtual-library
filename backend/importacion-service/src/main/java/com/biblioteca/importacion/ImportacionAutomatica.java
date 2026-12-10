package com.biblioteca.importacion;

import com.biblioteca.importacion.catalogo.CatalogoRemoto;
import com.biblioteca.importacion.catalogo.ServicioNoDisponibleException;
import java.time.Duration;
import java.util.concurrent.Executor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * Modo de un solo uso ({@code importacion.auto=true}): al arrancar pregunta a Catálogo cuántos libros
 * tiene y solo importa si hay menos de los esperados. Es idempotente: si se reinicia el contenedor con el
 * catálogo ya cargado, no hace nada. Si Catálogo aún no responde, reintenta unas cuantas veces.
 */
@Component
@ConditionalOnProperty(name = "importacion.auto", havingValue = "true")
public class ImportacionAutomatica implements ApplicationRunner {

    private static final Logger LOG = LoggerFactory.getLogger(ImportacionAutomatica.class);

    private final ImportacionService importaciones;
    private final CatalogoRemoto catalogo;
    private final Executor ejecutor;
    private final long umbral;
    private final int intentos;
    private final Duration espera;

    public ImportacionAutomatica(ImportacionService importaciones, CatalogoRemoto catalogo,
            @Qualifier("importacionEjecutor") Executor ejecutor,
            @Value("${importacion.libros-esperados:100000}") long librosEsperados,
            @Value("${importacion.auto-intentos:10}") int intentos,
            @Value("${importacion.auto-espera:10s}") Duration espera) {
        this.importaciones = importaciones;
        this.catalogo = catalogo;
        this.ejecutor = ejecutor;
        this.umbral = Math.max(librosEsperados, 1);
        this.intentos = intentos;
        this.espera = espera;
    }

    /** Al arrancar: si Catálogo tiene menos libros de los esperados, lanza la importación. */
    @Override
    public void run(ApplicationArguments args) {
        ejecutor.execute(this::comprobarEImportar);
    }

    void comprobarEImportar() {
        for (int intento = 1; intento <= intentos; intento++) {
            try {
                long libros = catalogo.contarLibros();
                if (libros >= umbral) {
                    LOG.info("Importación automática omitida: el catálogo ya tiene {} libros", libros);
                    return;
                }
                LOG.info("Importación automática: el catálogo tiene {} libros de {}; se importa", libros, umbral);
                importaciones.lanzar(ModoImportacion.AUTOMATICA, null);
                return;
            } catch (ImportacionEnCursoException ex) {
                return;
            } catch (ServicioNoDisponibleException ex) {
                LOG.warn("Importación automática: Catálogo no responde (intento {} de {})", intento, intentos);
                if (!esperar()) return;
            }
        }
        LOG.warn("Importación automática abandonada: Catálogo no ha respondido");
    }

    private boolean esperar() {
        try {
            Thread.sleep(espera.toMillis());
            return true;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return false;
        }
    }
}
