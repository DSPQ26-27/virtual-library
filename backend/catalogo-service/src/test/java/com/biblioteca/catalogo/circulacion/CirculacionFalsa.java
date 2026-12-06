package com.biblioteca.catalogo.circulacion;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.ResourceAccessException;

/**
 * Circulación (servicio de Préstamos) simulada en memoria para las pruebas de Catálogo. Sustituye al
 * cliente HTTP real ({@code @Primary}) y aplica las mismas reglas que prestamos-service: upsert idempotente,
 * 409 al retirar o marcar DISPONIBLE una copia con préstamo activo, versión que crece en cada cambio
 * de estado. Puede simular préstamos y devoluciones y una caída del servicio.
 */
@Component
@Primary
public class CirculacionFalsa implements CirculacionClient {

    private static final class Copia {
        long libroId; boolean activo; String estado; long version; String codigo; boolean conPrestamo;
    }

    private final Map<Long, Copia> copias = new ConcurrentHashMap<>();
    private final Set<Long> librosRetirados = ConcurrentHashMap.newKeySet();
    private final List<String> llamadas = new CopyOnWriteArrayList<>();
    private final AtomicBoolean caido = new AtomicBoolean();

    @Override
    public synchronized EstadoCirculacion actualizarEjemplar(long id, DatosCirculacion datos) {
        comprobarDisponible();
        llamadas.add("PUT /internal/ejemplares/" + id);
        Copia copia = copias.get(id);
        if (copia != null && copia.libroId != datos.libroId()) throw conflicto();
        if (copia != null && copia.conPrestamo && (!datos.activo() || "DISPONIBLE".equals(datos.estado()))) {
            throw conflicto();
        }
        if (copia == null) {
            copia = new Copia();
            copia.libroId = datos.libroId();
            copia.estado = "DISPONIBLE";
            copias.put(id, copia);
        }
        copia.activo = datos.activo();
        copia.codigo = datos.codigo();
        if (datos.estado() != null) cambiar(copia, datos.estado());
        return estado(id);
    }

    @Override
    public Map<String, Integer> retirarLibro(long id) {
        comprobarDisponible();
        llamadas.add("PUT /internal/libros/" + id + "/retirada");
        librosRetirados.add(id);
        return Map.of("ejemplares", (int) copias.values().stream().filter(c -> c.libroId == id).count());
    }

    // --- Simulación de lo que pasa en Préstamos ---

    /** Un estudiante se lleva la copia (préstamo activo): PRESTADO y versión nueva. */
    public synchronized EstadoCirculacion prestar(long id) {
        Copia copia = copias.get(id);
        copia.conPrestamo = true;
        cambiar(copia, "PRESTADO");
        return estado(id);
    }

    /** Devolución sin cola de espera: DISPONIBLE y versión nueva. */
    public synchronized EstadoCirculacion devolver(long id) {
        Copia copia = copias.get(id);
        copia.conPrestamo = false;
        cambiar(copia, "DISPONIBLE");
        return estado(id);
    }

    public EstadoCirculacion estado(long id) {
        Copia c = copias.get(id);
        return c == null ? null : new EstadoCirculacion(id, c.libroId, c.activo, c.estado, c.version);
    }

    public String codigo(long id) {
        Copia c = copias.get(id);
        return c == null ? null : c.codigo;
    }

    public boolean libroRetirado(long libroId) { return librosRetirados.contains(libroId); }

    public List<String> llamadas() { return List.copyOf(llamadas); }

    /** Simula que Préstamos no responde (error de conexión). */
    public void caido(boolean valor) { caido.set(valor); }

    public void reiniciar() {
        copias.clear();
        librosRetirados.clear();
        llamadas.clear();
        caido.set(false);
    }

    private static void cambiar(Copia copia, String nuevo) {
        if (!nuevo.equals(copia.estado)) {
            copia.estado = nuevo;
            copia.version++;
        }
    }

    private void comprobarDisponible() {
        if (caido.get()) throw new ResourceAccessException("Préstamos no disponible (simulado)");
    }

    private static HttpClientErrorException conflicto() {
        return HttpClientErrorException.create(HttpStatus.CONFLICT, "Conflict", HttpHeaders.EMPTY,
            "{\"codigo\":\"EJEMPLAR_CON_PRESTAMO_ACTIVO\"}".getBytes(StandardCharsets.UTF_8), StandardCharsets.UTF_8);
    }
}
