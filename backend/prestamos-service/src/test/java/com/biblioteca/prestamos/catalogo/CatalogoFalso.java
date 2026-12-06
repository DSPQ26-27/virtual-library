package com.biblioteca.prestamos.catalogo;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.ResourceAccessException;

/**
 * Servicio de Catálogo simulado en memoria para las pruebas de prestamos-service. Sustituye al cliente HTTP real
 * ({@code @Primary}; se desactiva con {@code pruebas.catalogo-falso=false}). Guarda libros (id, título,
 * retirado), los avisos del outbox recibidos y puede simular una caída del servicio.
 */
@Component
@Primary
@ConditionalOnProperty(name = "pruebas.catalogo-falso", havingValue = "true", matchIfMissing = true)
public class CatalogoFalso implements CatalogoClient {

    private static final AtomicLong IDS = new AtomicLong(500_000);

    private final Map<Long, LibroResumen> libros = new ConcurrentHashMap<>();
    private final List<AvisoEstado> avisos = new CopyOnWriteArrayList<>();
    private final AtomicBoolean caido = new AtomicBoolean();
    private volatile Runnable alRecibirAvisos = () -> {};

    // --- Datos de prueba ---

    /** Da de alta un libro en el catálogo simulado y devuelve su id. */
    public long libro(String titulo) {
        long id = IDS.incrementAndGet();
        libros.put(id, new LibroResumen(id, titulo, "Autor de prueba", null, false));
        return id;
    }

    public void retirar(long id) {
        libros.computeIfPresent(id, (k, l) -> new LibroResumen(l.id(), l.titulo(), l.autor(), l.isbn(), true));
    }

    /** Simula que Catálogo no responde (error de conexión). */
    public void caido(boolean valor) {
        caido.set(valor);
    }

    public List<AvisoEstado> avisos() {
        return List.copyOf(avisos);
    }

    public void olvidarAvisos() {
        avisos.clear();
    }

    /** Acción que se ejecuta mientras se recibe un lote de avisos (simula cambios concurrentes). */
    public void alRecibirAvisos(Runnable accion) {
        alRecibirAvisos = accion == null ? () -> {} : accion;
    }

    // --- CatalogoClient ---

    @Override
    public LibroResumen resumen(long id) {
        comprobarDisponible();
        LibroResumen libro = libros.get(id);
        if (libro == null) {
            throw HttpClientErrorException.create(HttpStatus.NOT_FOUND, "Not Found", HttpHeaders.EMPTY,
                new byte[0], StandardCharsets.UTF_8);
        }
        return libro;
    }

    @Override
    public List<LibroResumen> resumenes(IdsLibros ids) {
        comprobarDisponible();
        return ids.ids().stream().distinct().map(libros::get).filter(l -> l != null).toList();
    }

    @Override
    public Map<String, Integer> actualizarEstados(List<AvisoEstado> lote) {
        comprobarDisponible();
        alRecibirAvisos.run();
        avisos.addAll(lote);
        return Map.of("aplicados", lote.size());
    }

    private void comprobarDisponible() {
        if (caido.get()) throw new ResourceAccessException("Catálogo no disponible (simulado)");
    }
}
