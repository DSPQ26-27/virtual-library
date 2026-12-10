package com.biblioteca.prestamos.prestamo;

import com.biblioteca.prestamos.aviso.AvisoService;
import com.biblioteca.prestamos.aviso.TipoAviso;
import com.biblioteca.prestamos.catalogo.CatalogoRemoto;
import com.biblioteca.prestamos.catalogo.LibroNoEncontradoException;
import com.biblioteca.prestamos.catalogo.LibroResumen;
import com.biblioteca.prestamos.configuracion.ConfiguracionPrestamos;
import com.biblioteca.prestamos.configuracion.ConfiguracionPrestamosService;
import com.biblioteca.prestamos.espera.EstadoSolicitudEspera;
import com.biblioteca.prestamos.espera.SolicitudEsperaRepository;
import com.biblioteca.prestamos.usuarios.EstadoUsuario;
import com.biblioteca.prestamos.usuarios.UsuarioNoValidoException;
import com.biblioteca.prestamos.usuarios.UsuariosRemotos;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Préstamo, devolución y renovación (US07, US08, US09) con asignación FIFO de la lista de espera.
 *
 * <p>Todo se decide en una transacción local sobre {@code ejemplares_circulacion} con el bloqueo global
 * {@code coordinacion_prestamos} (§4 de ARQUITECTURA-MICROSERVICIOS); cada cambio de estado de una copia
 * deja su aviso en el outbox en la misma transacción. Las únicas llamadas a otros servicios son:
 * <ul>
 *   <li>Usuarios (estado del estudiante): antes de abrir la transacción, o con el bloqueo tomado para el
 *       lote de la cola FIFO. Si no responde: 503 y no cambia nada.</li>
 *   <li>Catálogo: el título para la respuesta (si no responde, sale sin título) y, solo cuando el libro no
 *       tiene ninguna copia en circulación, si existe (404) o no tiene ejemplares (409).</li>
 * </ul>
 *
 * <p>Las reglas (duración, máximo de préstamos activos y de renovaciones) son las de la configuración
 * vigente (US18): cada operación las lee una vez, dentro de la transacción y con el bloqueo tomado.
 */
@Service
public class PrestamoService {

    private final PrestamoRepository prestamos;
    private final UsuariosRemotos usuarios;
    private final CatalogoRemoto catalogo;
    private final SolicitudEsperaRepository solicitudesEspera;
    private final EjemplarCirculacionRepository circulacion;
    private final OutboxEjemplares outbox;
    private final ConfiguracionPrestamosService configuracion;
    private final AvisoService avisos;
    private final TransactionTemplate transaccion;

    public PrestamoService(PrestamoRepository prestamos, UsuariosRemotos usuarios, CatalogoRemoto catalogo,
            SolicitudEsperaRepository solicitudesEspera, PlatformTransactionManager transacciones,
            EjemplarCirculacionRepository circulacion, OutboxEjemplares outbox,
            ConfiguracionPrestamosService configuracion, AvisoService avisos) {
        this.prestamos = prestamos;
        this.usuarios = usuarios;
        this.catalogo = catalogo;
        this.solicitudesEspera = solicitudesEspera;
        this.circulacion = circulacion;
        this.outbox = outbox;
        this.configuracion = configuracion;
        this.avisos = avisos;
        this.transaccion = new TransactionTemplate(transacciones);
    }

    /** Lectura local en una consulta y una sola llamada a Catálogo para los títulos (degradable). */
    public MisPrestamosResponse misPrestamos(long usuarioId) {
        List<PrestamoListadoResponse.Fila> filas = transaccion.execute(estado -> prestamos.listarPropios(usuarioId));
        CatalogoRemoto.Titulos titulos = catalogo.titulos(filas.stream()
            .map(PrestamoListadoResponse.Fila::libroId).distinct().toList());
        var propios = filas.stream().map(f -> f.conTitulo(titulos.de(f.libroId()))).toList();
        var activos = propios.stream().filter(p -> p.estado() == EstadoPrestamo.ACTIVO)
            .sorted(Comparator.comparing(PrestamoListadoResponse::fechaVencimiento)
                .thenComparing(PrestamoListadoResponse::id)).toList();
        var historial = propios.stream().filter(p -> p.estado() != EstadoPrestamo.ACTIVO)
            .sorted(Comparator.comparing(PrestamoListadoResponse::fechaDevolucion,
                    Comparator.nullsLast(Comparator.reverseOrder()))
                .thenComparing(PrestamoListadoResponse::id)).toList();
        return new MisPrestamosResponse(activos, historial, !titulos.completos());
    }

    /**
     * Crea un préstamo: comprueba al estudiante en Usuarios y, con el bloqueo global, aplica las reglas
     * vigentes, toma la primera copia libre, la marca PRESTADO y la apunta en el outbox.
     */
    public PrestamoResponse prestar(long usuarioId, long libroId) {
        // 1. Antes de abrir la transacción: el estudiante debe existir en Usuarios (503 si no responde)
        usuarios.estado(usuarioId).orElseThrow(UsuarioNoValidoException::new);
        Prestamo prestamo;
        try {
            prestamo = transaccion.execute(estado -> prestarEnTransaccion(usuarioId, libroId));
        } catch (LibroSinCopiasException ex) {
            // Ninguna copia en circulación: Catálogo dice si el libro existe (409) o no (404)
            Optional<LibroResumen> libro = catalogo.libro(libroId);
            if (libro.isEmpty() || libro.get().retirado()) throw new LibroNoEncontradoException();
            throw new SinEjemplaresDisponiblesException();
        }
        // 6. Ya confirmado: el título es solo para mostrarlo (null si Catálogo no responde)
        return PrestamoResponse.from(prestamo, catalogo.titulos(List.of(libroId)).de(libroId));
    }

    private Prestamo prestarEnTransaccion(long usuarioId, long libroId) {
        // El bloqueo global ejecuta de una en una todas las operaciones de préstamos y espera
        solicitudesEspera.bloquearOperaciones();
        ConfiguracionPrestamos reglas = configuracion.vigente();

        // 2. Reglas del estudiante (máximo de préstamos activos de la configuración vigente)
        if (prestamos.tienePrestamosVencidos(usuarioId)) {
            throw new PrestamosVencidosException();
        }
        if (prestamos.countByUsuarioIdAndEstado(usuarioId, EstadoPrestamo.ACTIVO) >= reglas.getMaxPrestamosActivos()) {
            throw new LimitePrestamosException(reglas.getMaxPrestamosActivos());
        }

        // 3. El libro debe tener copias en circulación y no estar retirado
        if (!circulacion.existsByLibroId(libroId)) throw new LibroSinCopiasException();
        if (circulacion.existsByLibroIdAndLibroRetiradoTrue(libroId)) throw new LibroNoEncontradoException();

        // 4. Primera copia libre según circulación (fuente de verdad de la disponibilidad)
        EjemplarCirculacion copia = circulacion.findLibres(libroId).stream().findFirst()
            .orElseThrow(SinEjemplaresDisponiblesException::new);

        // 5. Préstamo, copia PRESTADO y aviso en el outbox, en la misma transacción
        Prestamo prestamo = registrarPrestamo(copia, usuarioId, reglas.getDiasPrestamo());
        outbox.registrar(copia);
        return prestamo;
    }

    /**
     * Devuelve un préstamo propio, libera la copia, la asigna al primero de la cola (FIFO) si lo hay y
     * registra el aviso y el outbox, todo en la misma transacción.
     */
    @Transactional
    public DevolucionResponse devolver(Long usuarioId, Long prestamoId) {
        solicitudesEspera.bloquearOperaciones();
        // El préstamo debe ser del usuario del token; su estado en Usuarios no cambia la devolución.
        Prestamo prestamo = prestamos.findPropioParaActualizar(prestamoId, usuarioId)
            .orElseThrow(PrestamoNoEncontradoException::new);
        if (!prestamo.isActivo()) throw new PrestamoYaDevueltoException();
        EjemplarCirculacion copia = prestamo.getEjemplar();
        if (!EjemplarCirculacion.PRESTADO.equals(copia.getEstado())) {
            // Préstamo activo sobre una copia libre: datos incoherentes, se revierte sin tocar nada
            throw new IllegalStateException("El ejemplar del préstamo no figura como prestado.");
        }

        prestamo.devolver();
        copia.liberar();
        // El préstamo anterior debe estar cerrado en SQL antes de insertar el nuevo.
        prestamos.flush();
        asignarSiguiente(copia);
        avisos.registrar(prestamo, TipoAviso.DEVOLUCION_REALIZADA);
        // Un solo aviso con el estado final (DISPONIBLE, o PRESTADO si se asignó a la cola)
        outbox.registrar(copia);
        return new DevolucionResponse(prestamo.getId(), prestamo.getEstado(), prestamo.getFechaDevolucion());
    }

    /**
     * Renueva un préstamo propio activo y no vencido, si quedan renovaciones según la configuración y no
     * hay estudiantes esperando ese libro sin copias libres.
     */
    public RenovacionResponse renovar(Long usuarioId, Long prestamoId) {
        // Antes de abrir la transacción (503 si Usuarios no responde)
        EstadoUsuario estudiante = usuarios.estado(usuarioId).orElseThrow(PrestamoNoEncontradoException::new);
        return transaccion.execute(estado -> renovarEnTransaccion(estudiante, prestamoId));
    }

    private RenovacionResponse renovarEnTransaccion(EstadoUsuario estudiante, Long prestamoId) {
        long usuarioId = estudiante.id();
        solicitudesEspera.bloquearOperaciones();
        Prestamo prestamo = prestamos.findPropioParaActualizar(prestamoId, usuarioId)
            .orElseThrow(PrestamoNoEncontradoException::new);
        ConfiguracionPrestamos reglas = configuracion.vigente();

        if (!prestamo.isActivo() || prestamo.getFechaDevolucion() != null) {
            throw new RenovacionRechazadaException("PRESTAMO_NO_ACTIVO", "Solo puedes renovar préstamos activos.");
        }
        if (!prestamo.getFechaVencimiento().isAfter(LocalDateTime.now())) {
            throw new RenovacionRechazadaException("PRESTAMO_VENCIDO", "No puedes renovar un préstamo vencido.");
        }
        if (prestamo.getNumeroRenovaciones() >= reglas.getMaxRenovaciones()) {
            throw new RenovacionRechazadaException("LIMITE_RENOVACIONES", limiteRenovaciones(reglas.getMaxRenovaciones()));
        }
        if (!estudiante.activo() || prestamos.tienePrestamosVencidos(usuarioId)) {
            throw new RenovacionRechazadaException("ESTUDIANTE_BLOQUEADO", "No puedes renovar mientras estés bloqueado.");
        }
        long libroId = prestamo.getEjemplar().getLibroId();
        if (solicitudesEspera.existsByLibroIdAndEstado(libroId, EstadoSolicitudEspera.PENDIENTE)
                && !circulacion.hayLibres(libroId)) {
            throw new RenovacionRechazadaException("LISTA_ESPERA_PENDIENTE",
                "Hay solicitudes pendientes para este libro y no quedan ejemplares libres.");
        }

        prestamo.renovar(reglas.getDiasPrestamo());
        return new RenovacionResponse(prestamo.getId(), prestamo.getEstado(),
            prestamo.getNumeroRenovaciones(), prestamo.getFechaVencimiento());
    }

    /** Asigna la copia recién devuelta al primer estudiante elegible de la cola (FIFO). */
    private void asignarSiguiente(EjemplarCirculacion copia) {
        if (!copia.isPrestable()) return;

        var cola = solicitudesEspera.findByLibroIdAndEstadoOrderByFechaSolicitudAscIdAsc(
                copia.getLibroId(), EstadoSolicitudEspera.PENDIENTE);

        if (cola.isEmpty()) return;

        // Una sola llamada a Usuarios para toda la cola, con el bloqueo tomado (timeout de 2 s).
        // Si falla, la excepción revierte también la devolución: mejor 503 que romper el orden FIFO.
        Map<Long, EstadoUsuario> estados = usuarios.estados(
                cola.stream().map(solicitud -> solicitud.getUsuarioId()).toList());
        ConfiguracionPrestamos reglas = configuracion.vigente();

        for (var solicitud : cola) {
            if (!esElegible(estados.get(solicitud.getUsuarioId()), reglas.getMaxPrestamosActivos())) continue;

            Prestamo asignado = registrarPrestamo(copia, solicitud.getUsuarioId(), reglas.getDiasPrestamo());
            solicitud.asignar();
            avisos.registrar(asignado, TipoAviso.RESERVA_DISPONIBLE);
            return;
        }
    }

    /** Préstamo con la duración vigente sobre una copia prestable; el índice V10 es la red de seguridad. */
    private Prestamo registrarPrestamo(EjemplarCirculacion copia, long usuarioId, int diasPrestamo) {
        copia.prestar();
        Prestamo prestamo;
        try {
            prestamo = prestamos.saveAndFlush(new Prestamo(copia, usuarioId, diasPrestamo));
        } catch (DataIntegrityViolationException ex) {
            throw new SinEjemplaresDisponiblesException();
        }
        avisos.registrar(prestamo, TipoAviso.PRESTAMO_REALIZADO);
        return prestamo;
    }

    /** Estudiante activo (según Usuarios), sin préstamos vencidos y por debajo del máximo vigente. */
    private boolean esElegible(EstadoUsuario estudiante, int maxPrestamosActivos) {
        return estudiante != null && estudiante.esEstudianteActivo()
                && !prestamos.tienePrestamosVencidos(estudiante.id())
                && prestamos.countByUsuarioIdAndEstado(estudiante.id(), EstadoPrestamo.ACTIVO)
                    < maxPrestamosActivos;
    }

    /** Texto del rechazo por renovaciones según el máximo vigente (0 = no se permite renovar). */
    static String limiteRenovaciones(int maximo) {
        if (maximo == 0) return "Las renovaciones no están permitidas.";
        return "Has alcanzado el límite de " + maximo + (maximo == 1 ? " renovación." : " renovaciones.");
    }

    /** El libro no tiene ninguna copia en circulación (revierte la transacción; se aclara con Catálogo). */
    static class LibroSinCopiasException extends RuntimeException {
        LibroSinCopiasException() { super(null, null, false, false); }
    }
}
