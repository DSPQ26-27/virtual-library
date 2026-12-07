package com.biblioteca.prestamos.usuarios;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;
import com.biblioteca.comun.http.FalloTransitorio;
import org.springframework.resilience.annotation.Retryable;
import org.springframework.stereotype.Component;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClientException;

/**
 * Consulta el estado de los usuarios al servicio de Usuarios. Se falla en cerrado: cualquier error
 * de red, timeout o respuesta inesperada se convierte en {@link ServicioNoDisponibleException} (503)
 * para que la operación no cambie nada. Solo un 404 significa «el usuario no existe».
 *
 * <p>Reintentos (#105): {@link #estado} es una lectura y se llama antes de tomar el bloqueo
 * {@code coordinacion_prestamos}, así que repite una vez los fallos transitorios
 * ({@link FalloTransitorio}). {@link #estados} se llama con el bloqueo tomado (FIFO de la devolución) y
 * no se repite nunca: su espera máxima es la del cliente (1 s de conexión + 2 s de lectura).
 * La consulta descriptiva {@link #resumenes} de US13 se degrada sin nombres/correos si falla;
 * no se utiliza para autorizar préstamos ni decidir elegibilidad.
 */
@Component
public class UsuariosRemotos {

    static final String SERVICIO = "usuarios";
    private static final Logger LOG = LoggerFactory.getLogger(UsuariosRemotos.class);

    private final UsuariosClient cliente;

    public UsuariosRemotos(UsuariosClient cliente) {
        this.cliente = cliente;
    }

    /** Estado de un usuario, o vacío si Usuarios responde 404. */
    @Retryable(predicate = FalloTransitorio.class,
        maxRetriesString = "${servicios.usuarios.reintentos:1}",
        delayString = "${servicios.usuarios.reintento-espera-ms:200}",
        multiplierString = "${servicios.usuarios.reintento-multiplicador:2}")
    public Optional<EstadoUsuario> estado(long id) {
        try {
            return Optional.of(requerido(cliente.estado(id)));
        } catch (HttpClientErrorException.NotFound ex) {
            return Optional.empty();
        } catch (RestClientException | IllegalStateException ex) {
            throw new ServicioNoDisponibleException(SERVICIO, ex);
        }
    }

    /**
     * Estados de varios usuarios en una sola llamada, indexados por id (los desconocidos no aparecen).
     * Sin reintentos: se llama con el bloqueo de coordinación tomado.
     */
    public Map<Long, EstadoUsuario> estados(Collection<Long> ids) {
        if (ids.isEmpty()) {
            return Map.of();
        }
        try {
            List<EstadoUsuario> estados = requerido(cliente.estados(new IdsRequest(List.copyOf(new LinkedHashSet<>(ids)))));
            return estados.stream().collect(Collectors.toMap(EstadoUsuario::id, Function.identity(), (a, b) -> a));
        } catch (RestClientException | IllegalStateException ex) {
            throw new ServicioNoDisponibleException(SERVICIO, ex);
        }
    }

    /**
     * US13: datos descriptivos por lotes, fuera de una transacción. Si Usuarios falla, se conservan
     * los préstamos sin nombres/correos. No altera la política de fallo cerrado de estado/estados.
     */
    public Map<Long, UsuarioResumen> resumenes(Collection<Long> ids) {
        if (ids.isEmpty()) return Map.of();
        var solicitados = new LinkedHashSet<>(ids);
        try {
            List<UsuarioResumen> respuesta = requerido(cliente.resumenes(new IdsRequest(List.copyOf(solicitados))));
            if (respuesta.stream().anyMatch(usuario -> usuario == null || usuario.id() <= 0 ||
                    usuario.nombre() == null || usuario.nombre().isBlank() ||
                    usuario.email() == null || usuario.email().isBlank())) {
                throw new IllegalStateException("Respuesta de resúmenes de Usuarios no válida.");
            }
            return respuesta.stream().filter(usuario -> solicitados.contains(usuario.id()))
                .collect(Collectors.toMap(UsuarioResumen::id, Function.identity(), (a, b) -> a));
        } catch (RestClientException | IllegalStateException ex) {
            LOG.warn("Usuarios no responde; se devuelven los préstamos sin datos personales.");
            return Map.of();
        }
    }

    private static <T> T requerido(T respuesta) {
        if (respuesta == null) {
            throw new IllegalStateException("Respuesta vacía del servicio de Usuarios.");
        }
        return respuesta;
    }
}
