package com.biblioteca.catalogo;

import com.biblioteca.catalogo.circulacion.CirculacionRemota;
import com.biblioteca.catalogo.circulacion.EstadoCirculacion;
import java.util.List;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Alta, edición y retirada de ejemplares. La ficha (código, libro, activo) es de Catálogo; la
 * circulación (si se puede prestar) la decide Préstamos. Cada cambio se le comunica dentro de la
 * transacción local (§4.5): si responde 409 (préstamo activo) o no responde (503), se revierte.
 */
@Service
public class EjemplarGestionService {

    private final LibroRepository libros;
    private final EjemplarRepository ejemplares;
    private final CirculacionRemota circulacion;

    public EjemplarGestionService(LibroRepository libros, EjemplarRepository ejemplares,
            CirculacionRemota circulacion) {
        this.libros = libros;
        this.ejemplares = ejemplares;
        this.circulacion = circulacion;
    }

    /** El estado sale de la réplica (outbox); puede ir unos segundos por detrás de Préstamos. */
    @Transactional(readOnly = true)
    public EjemplaresResponse listar(Long libroId) {
        if (!libros.existsById(libroId)) throw new LibroNoEncontradoException();
        List<Ejemplar> lista = ejemplares.findByLibroIdOrderByIdAsc(libroId);
        List<EjemplarResponse> respuesta = lista.stream().map(EjemplarResponse::from).toList();
        return new EjemplaresResponse(respuesta, lista.size(),
            lista.stream().filter(Ejemplar::isPrestable).count());
    }

    /** Crea la copia y la da de alta en Préstamos dentro de la misma transacción. */
    @Transactional
    public EjemplarResponse crear(Long libroId, EjemplarRequest datos) {
        Libro libro = libros.findById(libroId).orElseThrow(LibroNoEncontradoException::new);
        comprobarCodigoLibre(datos.codigo(), null);
        Ejemplar ejemplar = new Ejemplar(libro, datos.codigo());
        ejemplar.actualizarDatos(datos.codigo(), datos.estado());
        guardar(ejemplar);                                   // id generado antes de llamar a Préstamos
        return sincronizar(ejemplar, true, datos.estado());
    }

    /** Edita la copia y comunica el cambio a Préstamos (que decide si es compatible con sus préstamos). */
    @Transactional
    public EjemplarResponse editar(Long libroId, Long ejemplarId, EjemplarRequest datos) {
        Ejemplar ejemplar = buscar(libroId, ejemplarId);
        if (!ejemplar.isActivo()) throw new EjemplarRetiradoException();
        comprobarCodigoLibre(datos.codigo(), ejemplarId);
        // Primero Préstamos: rechaza (409) marcar DISPONIBLE un ejemplar con un préstamo activo, y si no
        // responde (503) la ficha no llega a cambiar.
        EstadoCirculacion confirmado = circulacion.actualizarEjemplar(ejemplarId, libroId, true,
            datos.estado().name(), datos.codigo());
        ejemplar.actualizarDatos(datos.codigo(), datos.estado());
        ejemplar.aplicarCirculacion(confirmado.estado(), confirmado.version());
        guardar(ejemplar);
        return EjemplarResponse.from(ejemplar);
    }

    /** Retira la copia (sin borrarla) y lo comunica a Préstamos; 409 si tiene un préstamo activo. */
    @Transactional
    public void retirar(Long libroId, Long ejemplarId) {
        Ejemplar ejemplar = buscar(libroId, ejemplarId);
        if (!ejemplar.isActivo()) return;
        if (ejemplar.getEstado() == EstadoEjemplar.PRESTADO) {
            throw new EjemplarConPrestamoActivoException("No se puede retirar un ejemplar con un préstamo activo.");
        }
        // Préstamos responde 409 si tiene un préstamo activo que la réplica aún no refleja
        circulacion.actualizarEjemplar(ejemplarId, libroId, false, null, ejemplar.getCodigo());
        ejemplar.retirar();
    }

    /** Alta en circulación (PUT /internal/ejemplares/{id}) y réplica actualizada con su respuesta. */
    private EjemplarResponse sincronizar(Ejemplar ejemplar, boolean activo, EstadoEjemplar estado) {
        EstadoCirculacion confirmado = circulacion.actualizarEjemplar(ejemplar.getId(), ejemplar.getLibro().getId(),
            activo, estado.name(), ejemplar.getCodigo());
        ejemplar.aplicarCirculacion(confirmado.estado(), confirmado.version());
        return EjemplarResponse.from(ejemplar);
    }

    private Ejemplar buscar(Long libroId, Long ejemplarId) {
        return ejemplares.findByIdAndLibroId(ejemplarId, libroId)
            .orElseThrow(EjemplarNoEncontradoException::new);
    }

    private void comprobarCodigoLibre(String codigo, Long idActual) {
        if (ejemplares.findByCodigo(codigo).filter(e -> !e.getId().equals(idActual)).isPresent()) {
            throw new CodigoEjemplarDuplicadoException();
        }
    }

    private void guardar(Ejemplar ejemplar) {
        try {
            ejemplares.saveAndFlush(ejemplar);
        } catch (DataIntegrityViolationException ex) {
            // La restricción UNIQUE protege también frente a altas simultáneas.
            throw new CodigoEjemplarDuplicadoException();
        }
    }
}
