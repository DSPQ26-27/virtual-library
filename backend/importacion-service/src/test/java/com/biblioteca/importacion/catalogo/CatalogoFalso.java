package com.biblioteca.importacion.catalogo;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;

/**
 * Catálogo simulado en memoria para las pruebas de Importación ({@code @Primary}): upsert idempotente por
 * clave de Open Library (como el real), tamaños de los lotes recibidos, sincronizaciones y caída simulada
 * (también a partir de un número de lote, para probar una importación cortada a mitad).
 */
@Component
@Primary
public class CatalogoFalso implements CatalogoClient {

    private final Map<String, LibroImportado> libros = new ConcurrentHashMap<>();
    private final List<Integer> lotes = new CopyOnWriteArrayList<>();
    private final AtomicInteger sincronizaciones = new AtomicInteger();
    private final AtomicBoolean caido = new AtomicBoolean();
    private volatile int caerTrasLotes = -1;
    private volatile long librosPrevios;

    @Override
    public ResultadoLote importarLote(LoteImportacion lote) {
        if (caerTrasLotes >= 0 && lotes.size() >= caerTrasLotes) caido.set(true);
        comprobar();
        lotes.add(lote.libros().size());
        int nuevos = 0;
        for (LibroImportado libro : lote.libros()) if (libros.putIfAbsent(libro.openlibraryKey(), libro) == null) nuevos++;
        return new ResultadoLote(nuevos, lote.libros().size() - nuevos, 0, 0);
    }

    @Override
    public Map<String, Long> recuento() {
        comprobar();
        return Map.of("libros", librosPrevios + libros.size());
    }

    @Override
    public Map<String, Integer> sincronizarCirculacion() {
        comprobar();
        sincronizaciones.incrementAndGet();
        return Map.of("ejemplares", 4);
    }

    private void comprobar() {
        if (caido.get()) throw new ResourceAccessException("Catálogo no disponible (simulado)");
    }

    public void caido(boolean valor) { caido.set(valor); }
    public void caerTrasLotes(int n) { caerTrasLotes = n; }
    public void librosPrevios(long n) { librosPrevios = n; }
    public List<Integer> lotes() { return List.copyOf(lotes); }
    public int sincronizaciones() { return sincronizaciones.get(); }
    public Map<String, LibroImportado> libros() { return Map.copyOf(libros); }

    public void reiniciar() {
        libros.clear();
        lotes.clear();
        sincronizaciones.set(0);
        caido.set(false);
        caerTrasLotes = -1;
        librosPrevios = 0;
    }
}
