package com.biblioteca.prestamos.catalogo;

import com.biblioteca.prestamos.usuarios.ServicioNoDisponibleException;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import com.biblioteca.comun.http.FalloTransitorio;
import org.springframework.resilience.annotation.Retryable;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClientException;

/**
 * Llamadas al servicio de Catálogo. Comprobar que un libro existe falla en cerrado (503 si Catálogo no
 * responde); los títulos para mostrar se degradan (§8): si Catálogo no responde, la lista sale sin
 * títulos y con {@code datosIncompletos}, en lugar de fallar.
 *
 * <p>Reintentos (#105): {@link #libro} repite una vez los fallos transitorios ({@link FalloTransitorio});
 * se llama sin bloqueo ni transacción abiertos. {@link #titulos} no se repite: ya se degrada sin fallar y
 * un reintento solo retrasaría la respuesta. {@link #enviarEstados} tampoco: el outbox lo vuelve a
 * intentar en la siguiente vuelta del planificador ({@code outbox.intervalo}).
 */
@Component
public class CatalogoRemoto {

    static final String SERVICIO = "catálogo";
    private static final Logger LOG = LoggerFactory.getLogger(CatalogoRemoto.class);

    /** Títulos por id de libro; {@code completos} es false si Catálogo no ha respondido. */
    public record Titulos(Map<Long, String> porLibro, boolean completos) {
        public String de(Long libroId) { return porLibro.get(libroId); }
    }

    private final CatalogoClient cliente;

    public CatalogoRemoto(CatalogoClient cliente) {
        this.cliente = cliente;
    }

    /** Resumen de un libro, o vacío si Catálogo responde 404. 503 si no responde. */
    @Retryable(predicate = FalloTransitorio.class,
        maxRetriesString = "${servicios.catalogo.reintentos:1}",
        delayString = "${servicios.catalogo.reintento-espera-ms:200}",
        multiplierString = "${servicios.catalogo.reintento-multiplicador:2}")
    public Optional<LibroResumen> libro(long id) {
        try {
            return Optional.of(requerido(cliente.resumen(id)));
        } catch (HttpClientErrorException.NotFound ex) {
            return Optional.empty();
        } catch (RestClientException | IllegalStateException ex) {
            throw new ServicioNoDisponibleException(SERVICIO, ex);
        }
    }

    /** Títulos de varios libros en una sola llamada; si Catálogo falla, sin títulos y marcados incompletos. */
    public Titulos titulos(Collection<Long> libroIds) {
        if (libroIds.isEmpty()) return new Titulos(Map.of(), true);
        try {
            List<LibroResumen> resumenes = requerido(cliente.resumenes(
                new IdsLibros(List.copyOf(new LinkedHashSet<>(libroIds)))));
            return new Titulos(resumenes.stream().filter(r -> r.titulo() != null)
                .collect(Collectors.toMap(LibroResumen::id, LibroResumen::titulo, (a, b) -> a)), true);
        } catch (RestClientException | IllegalStateException ex) {
            LOG.warn("Catálogo no responde; se devuelven los datos sin títulos: {}", ex.getMessage());
            return new Titulos(Map.of(), false);
        }
    }

    /** Envía un lote de avisos del outbox; lanza ServicioNoDisponibleException si no se ha entregado. */
    public void enviarEstados(List<AvisoEstado> avisos) {
        try {
            cliente.actualizarEstados(avisos);
        } catch (RestClientException ex) {
            throw new ServicioNoDisponibleException(SERVICIO, ex);
        }
    }

    private static <T> T requerido(T respuesta) {
        if (respuesta == null) throw new IllegalStateException("Respuesta vacía del servicio de Catálogo.");
        return respuesta;
    }
}
