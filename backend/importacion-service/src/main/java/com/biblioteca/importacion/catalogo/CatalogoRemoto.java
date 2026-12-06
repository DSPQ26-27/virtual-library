package com.biblioteca.importacion.catalogo;

import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientException;

/** Llamadas a Catálogo: cualquier error (red, timeout, 4xx/5xx o respuesta vacía) es ServicioNoDisponible. */
@Component
public class CatalogoRemoto {

    static final String SERVICIO = "catálogo";

    private final CatalogoClient cliente;

    public CatalogoRemoto(CatalogoClient cliente) {
        this.cliente = cliente;
    }

    public ResultadoLote importarLote(List<LibroImportado> libros) {
        return llamar(() -> cliente.importarLote(new LoteImportacion(libros)));
    }

    public long contarLibros() {
        Map<String, Long> recuento = llamar(cliente::recuento);
        Long libros = recuento.get("libros");
        if (libros == null) throw new ServicioNoDisponibleException(SERVICIO, null);
        return libros;
    }

    public int sincronizarCirculacion() {
        Integer ejemplares = llamar(cliente::sincronizarCirculacion).get("ejemplares");
        return ejemplares == null ? 0 : ejemplares;
    }

    private interface Llamada<T> { T hacer(); }

    private static <T> T llamar(Llamada<T> llamada) {
        try {
            T respuesta = llamada.hacer();
            if (respuesta == null) throw new IllegalStateException("Respuesta vacía del servicio de Catálogo.");
            return respuesta;
        } catch (RestClientException | IllegalStateException ex) {
            throw new ServicioNoDisponibleException(SERVICIO, ex);
        }
    }
}
