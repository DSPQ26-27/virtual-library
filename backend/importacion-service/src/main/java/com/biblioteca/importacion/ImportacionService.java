package com.biblioteca.importacion;

import com.biblioteca.importacion.catalogo.CatalogoRemoto;
import com.biblioteca.importacion.catalogo.LibroImportado;
import com.biblioteca.importacion.catalogo.ResultadoLote;
import com.biblioteca.importacion.catalogo.ServicioNoDisponibleException;
import com.biblioteca.importacion.csv.CatalogoNoValidoException;
import com.biblioteca.importacion.csv.LectorCatalogo;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Importaciones del catálogo (lógica de scripts/importar_catalogo_100k.ps1/.sql, ahora por HTTP):
 * <ol>
 *   <li>Lee y valida los tres CSV del ZIP; si hay errores, FALLIDA sin enviar nada.</li>
 *   <li>Envía los libros a Catálogo en lotes de {@code importacion.tamano-lote} (1.000–5.000). Cada lote es
 *       un upsert idempotente: repetir una importación interrumpida no duplica libros.</li>
 *   <li>Pide a Catálogo que dé de alta en circulación los ejemplares (solo los libros con copias).</li>
 * </ol>
 * Se ejecuta en segundo plano (una importación cada vez); el progreso queda en la tabla importaciones.
 */
@Service
public class ImportacionService {

    private static final Logger LOG = LoggerFactory.getLogger(ImportacionService.class);
    private static final List<EstadoImportacion> ACTIVAS = List.of(EstadoImportacion.PENDIENTE, EstadoImportacion.EN_CURSO);

    private final ImportacionRepository importaciones;
    private final CatalogoRemoto catalogo;
    private final Executor ejecutor;
    private final TransactionTemplate transaccion;
    private final String archivo;
    private final int tamanoLote;
    private final int librosEsperados;

    public ImportacionService(ImportacionRepository importaciones, CatalogoRemoto catalogo,
            @Qualifier("importacionEjecutor") Executor ejecutor, PlatformTransactionManager transacciones,
            @Value("${importacion.archivo}") String archivo,
            @Value("${importacion.tamano-lote:2000}") int tamanoLote,
            @Value("${importacion.libros-esperados:100000}") int librosEsperados) {
        if (tamanoLote < 1000 || tamanoLote > 5000) {
            throw new IllegalArgumentException("importacion.tamano-lote debe estar entre 1000 y 5000: " + tamanoLote);
        }
        this.importaciones = importaciones;
        this.catalogo = catalogo;
        this.ejecutor = ejecutor;
        this.transaccion = new TransactionTemplate(transacciones);
        this.archivo = archivo;
        this.tamanoLote = tamanoLote;
        this.librosEsperados = librosEsperados;
    }

    /** Registra una importación PENDIENTE y la lanza en segundo plano. 409 si ya hay una activa. */
    public synchronized ImportacionResponse lanzar(ModoImportacion modo, Long usuarioId) {
        Importacion nueva = transaccion.execute(estado -> {
            if (importaciones.existsByEstadoIn(ACTIVAS)) throw new ImportacionEnCursoException();
            return importaciones.saveAndFlush(new Importacion(modo, archivo, usuarioId));
        });
        long id = nueva.getId();
        ejecutor.execute(() -> ejecutar(id));
        return consultar(id);
    }

    /** Estado de una importación. */
    public ImportacionResponse consultar(long id) {
        return transaccion.execute(estado -> importaciones.findById(id).map(ImportacionResponse::from)
            .orElseThrow(ImportacionNoEncontradaException::new));
    }

    /** Las 20 importaciones más recientes. */
    public List<ImportacionResponse> recientes() {
        return transaccion.execute(estado ->
            importaciones.findTop20ByOrderByIdDesc().stream().map(ImportacionResponse::from).toList());
    }

    void ejecutar(long id) {
        actualizar(id, Importacion::iniciar);
        try {
            List<LibroImportado> libros = new LectorCatalogo(librosEsperados).leer(Path.of(archivo));
            actualizar(id, i -> i.leidas(libros.size()));
            for (int desde = 0; desde < libros.size(); desde += tamanoLote) {
                List<LibroImportado> lote = libros.subList(desde, Math.min(desde + tamanoLote, libros.size()));
                ResultadoLote resultado = catalogo.importarLote(lote);
                actualizar(id, i -> i.loteEnviado(lote.size(), resultado.insertados(), resultado.existentes()));
            }
            int ejemplares = catalogo.sincronizarCirculacion();
            actualizar(id, i -> i.completar(ejemplares));
            LOG.info("Importación {} completada: {} libros leídos", id, libros.size());
        } catch (CatalogoNoValidoException ex) {
            actualizar(id, i -> i.fallar(ex.getErrores()));
        } catch (ServicioNoDisponibleException ex) {
            LOG.warn("Importación {} fallida: Catálogo no responde ({})", id, ex.getCause() == null ? "" : ex.getCause().getMessage());
            actualizar(id, i -> i.fallar(List.of(ex.getMessage() + " Los lotes ya enviados se conservan y "
                + "repetir la importación no los duplica.")));
        } catch (RuntimeException ex) {
            LOG.error("Importación {} fallida por un error inesperado", id, ex);
            actualizar(id, i -> i.fallar(List.of("Error inesperado: " + ex.getMessage())));
        }
    }

    /** Al arrancar: una importación que seguía activa se cortó con el servicio, se marca FALLIDA. */
    @EventListener(ApplicationReadyEvent.class)
    public void marcarInterrumpidas() {
        transaccion.executeWithoutResult(estado -> importaciones.findByEstadoIn(ACTIVAS).forEach(i ->
            i.fallar(List.of("Interrumpida: el servicio se reinició antes de terminar. Puedes lanzarla de nuevo."))));
    }

    private void actualizar(long id, Consumer<Importacion> cambio) {
        transaccion.executeWithoutResult(estado -> cambio.accept(importaciones.findById(id).orElseThrow()));
    }
}
