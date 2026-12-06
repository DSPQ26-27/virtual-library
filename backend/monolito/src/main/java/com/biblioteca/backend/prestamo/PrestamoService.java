package com.biblioteca.backend.prestamo;

import com.biblioteca.backend.catalogo.Ejemplar;
import com.biblioteca.backend.catalogo.EjemplarRepository;
import com.biblioteca.backend.catalogo.Libro;
import com.biblioteca.backend.catalogo.LibroNoEncontradoException;
import com.biblioteca.backend.catalogo.LibroRepository;
import com.biblioteca.backend.espera.EstadoSolicitudEspera;
import com.biblioteca.backend.espera.SolicitudEsperaRepository;
import com.biblioteca.backend.usuarios.EstadoUsuario;
import com.biblioteca.backend.usuarios.UsuarioNoValidoException;
import com.biblioteca.backend.usuarios.UsuariosRemotos;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.Map;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Préstamo, devolución y renovación (US07, US08, US09) con asignación FIFO de la lista de espera.
 *
 * <p>El estado de los estudiantes (activo y rol) lo da el servicio de Usuarios. Para préstamo y
 * renovación se pide antes de abrir la transacción; en la devolución, el lote de la cola FIFO se pide
 * con el bloqueo tomado (timeout corto). Si Usuarios no responde, la operación devuelve 503 y no cambia
 * nada (ServicioNoDisponibleException revierte la transacción).
 *
 * <p>Ya no se bloquea la fila del usuario ({@code SELECT ... FOR UPDATE} sobre usuarios): la tabla es del
 * servicio de Usuarios. No hace falta, porque todas las operaciones que cambian préstamos o la lista de
 * espera toman primero el bloqueo global {@code coordinacion_prestamos}, que ya ejecuta de una en una
 * las peticiones simultáneas del mismo estudiante (límite de 5 y vencidos se comprueban dentro).
 */
@Service
public class PrestamoService {

    /** Máximo de préstamos activos por estudiante (US07). */
    public static final int MAX_PRESTAMOS_ACTIVOS = 5;

    private final PrestamoRepository prestamos;
    private final UsuariosRemotos usuarios;
    private final LibroRepository libros;
    private final EjemplarRepository ejemplares;
    private final SolicitudEsperaRepository solicitudesEspera;
    private final TransactionTemplate transaccion;

    public PrestamoService(PrestamoRepository prestamos, UsuariosRemotos usuarios,
            LibroRepository libros, EjemplarRepository ejemplares, SolicitudEsperaRepository solicitudesEspera,
            PlatformTransactionManager transacciones) {
        this.prestamos = prestamos;
        this.usuarios = usuarios;
        this.libros = libros;
        this.ejemplares = ejemplares;
        this.solicitudesEspera = solicitudesEspera;
        this.transaccion = new TransactionTemplate(transacciones);
    }

    @Transactional(readOnly = true)
    public MisPrestamosResponse misPrestamos(long usuarioId) {
        var propios = prestamos.listarPropios(usuarioId);
        var activos = propios.stream().filter(p -> p.estado() == EstadoPrestamo.ACTIVO)
            .sorted(Comparator.comparing(PrestamoListadoResponse::fechaVencimiento)
                .thenComparing(PrestamoListadoResponse::id)).toList();
        var historial = propios.stream().filter(p -> p.estado() != EstadoPrestamo.ACTIVO)
            .sorted(Comparator.comparing(PrestamoListadoResponse::fechaDevolucion,
                    Comparator.nullsLast(Comparator.reverseOrder()))
                .thenComparing(PrestamoListadoResponse::id)).toList();
        return new MisPrestamosResponse(activos, historial);
    }

    public PrestamoResponse prestar(long usuarioId, long libroId) {
        // 1. Antes de abrir la transacción: el estudiante debe existir en Usuarios (503 si no responde)
        usuarios.estado(usuarioId).orElseThrow(UsuarioNoValidoException::new);
        return transaccion.execute(estado -> prestarEnTransaccion(usuarioId, libroId));
    }

    private PrestamoResponse prestarEnTransaccion(long usuarioId, long libroId) {
        // El bloqueo global ejecuta de una en una las peticiones simultáneas del estudiante
        solicitudesEspera.bloquearOperaciones();

        // 2. Reglas del estudiante
        if (prestamos.tienePrestamosVencidos(usuarioId)) {
            throw new PrestamosVencidosException();
        }
        if (prestamos.countByUsuarioIdAndEstado(usuarioId, EstadoPrestamo.ACTIVO) >= MAX_PRESTAMOS_ACTIVOS) {
            throw new LimitePrestamosException();
        }

        // 3. Bloquear el libro: las peticiones del mismo libro van de una en una
        Libro libro = libros.findParaPrestamo(libroId)
            .orElseThrow(LibroNoEncontradoException::new);

        // 4. Elegir automáticamente el primer ejemplar libre
        Ejemplar ejemplar = ejemplares.findPrestables(libro.getId()).stream().findFirst()
            .orElseThrow(SinEjemplaresDisponiblesException::new);

        // 5. Registrar el préstamo y marcar el ejemplar como prestado (misma transacción)
        ejemplar.prestar();
        try {
            return PrestamoResponse.from(prestamos.saveAndFlush(new Prestamo(ejemplar, usuarioId)));
        } catch (DataIntegrityViolationException ex) {
            // Red de seguridad: un solo préstamo activo por ejemplar (V10)
            throw new SinEjemplaresDisponiblesException();
        }
    }

    @Transactional
    public DevolucionResponse devolver(Long usuarioId, Long prestamoId) {
        solicitudesEspera.bloquearOperaciones();
        // El préstamo debe ser del usuario del token; su estado en Usuarios no cambia la devolución.
        var ubicacion = prestamos.localizarPropio(prestamoId, usuarioId)
            .orElseThrow(PrestamoNoEncontradoException::new);
        libros.findParaDevolucion(ubicacion.getLibroId()).orElseThrow(PrestamoNoEncontradoException::new);
        Ejemplar ejemplar = ejemplares.findByIdAndLibroId(ubicacion.getEjemplarId(), ubicacion.getLibroId())
            .orElseThrow(PrestamoNoEncontradoException::new);
        Prestamo prestamo = prestamos.findPropioParaActualizar(prestamoId, usuarioId)
            .orElseThrow(PrestamoNoEncontradoException::new);
        if (!prestamo.isActivo()) throw new PrestamoYaDevueltoException();
        if (!prestamo.getEjemplar().getId().equals(ejemplar.getId())) {
            throw new IllegalStateException("El ejemplar del préstamo ha cambiado.");
        }
        prestamo.devolver();
        ejemplar.liberarTrasDevolucion();
        // El préstamo anterior debe estar cerrado en SQL antes de insertar el nuevo.
        prestamos.flush();
        asignarSiguiente(ejemplar);
        return new DevolucionResponse(prestamo.getId(), prestamo.getEstado(), prestamo.getFechaDevolucion());
    }

    public RenovacionResponse renovar(Long usuarioId, Long prestamoId) {
        // Antes de abrir la transacción (503 si Usuarios no responde)
        EstadoUsuario estudiante = usuarios.estado(usuarioId).orElseThrow(PrestamoNoEncontradoException::new);
        return transaccion.execute(estado -> renovarEnTransaccion(estudiante, prestamoId));
    }

    private RenovacionResponse renovarEnTransaccion(EstadoUsuario estudiante, Long prestamoId) {
        long usuarioId = estudiante.id();
        solicitudesEspera.bloquearOperaciones();
        var ubicacion = prestamos.localizarPropio(prestamoId, usuarioId)
            .orElseThrow(PrestamoNoEncontradoException::new);
        // Mismo orden que US07/US08: serializa con los préstamos y las devoluciones del libro.
        libros.findParaDevolucion(ubicacion.getLibroId()).orElseThrow(PrestamoNoEncontradoException::new);
        Prestamo prestamo = prestamos.findPropioParaActualizar(prestamoId, usuarioId)
            .orElseThrow(PrestamoNoEncontradoException::new);

        if (!prestamo.isActivo() || prestamo.getFechaDevolucion() != null) {
            throw new RenovacionRechazadaException("PRESTAMO_NO_ACTIVO", "Solo puedes renovar préstamos activos.");
        }
        if (!prestamo.getFechaVencimiento().isAfter(LocalDateTime.now())) {
            throw new RenovacionRechazadaException("PRESTAMO_VENCIDO", "No puedes renovar un préstamo vencido.");
        }
        if (prestamo.getNumeroRenovaciones() >= Prestamo.MAX_RENOVACIONES) {
            throw new RenovacionRechazadaException("LIMITE_RENOVACIONES", "Has alcanzado el límite de 2 renovaciones.");
        }
        if (!estudiante.activo() || prestamos.tienePrestamosVencidos(usuarioId)) {
            throw new RenovacionRechazadaException("ESTUDIANTE_BLOQUEADO", "No puedes renovar mientras estés bloqueado.");
        }
        if (solicitudesEspera.existsByLibroIdAndEstado(ubicacion.getLibroId(), EstadoSolicitudEspera.PENDIENTE)
                && ejemplares.findPrestables(ubicacion.getLibroId()).isEmpty()) {
            throw new RenovacionRechazadaException("LISTA_ESPERA_PENDIENTE",
                "Hay solicitudes pendientes para este libro y no quedan ejemplares libres.");
        }

        prestamo.renovar();
        return new RenovacionResponse(prestamo.getId(), prestamo.getEstado(),
            prestamo.getNumeroRenovaciones(), prestamo.getFechaVencimiento());
    }

    private void asignarSiguiente(Ejemplar ejemplar) {
        if (!ejemplar.isPrestable() || ejemplar.getLibro().isRetirado()) return;

        var cola = solicitudesEspera.findByLibroIdAndEstadoOrderByFechaSolicitudAscIdAsc(
                ejemplar.getLibro().getId(), EstadoSolicitudEspera.PENDIENTE);

        if (cola.isEmpty()) return;

        // Una sola llamada a Usuarios para toda la cola, con el bloqueo tomado (timeout de 2 s).
        // Si falla, la excepción revierte también la devolución: mejor 503 que romper el orden FIFO.
        Map<Long, EstadoUsuario> estados = usuarios.estados(
                cola.stream().map(solicitud -> solicitud.getUsuarioId()).toList());

        for (var solicitud : cola) {
            if (!esElegible(estados.get(solicitud.getUsuarioId()))) continue;

            ejemplar.prestar();
            prestamos.saveAndFlush(new Prestamo(ejemplar, solicitud.getUsuarioId()));
            solicitud.asignar();
            return;
        }
    }

    /** Estudiante activo (según Usuarios), sin préstamos vencidos y por debajo del límite de 5. */
    private boolean esElegible(EstadoUsuario estudiante) {
        return estudiante != null && estudiante.esEstudianteActivo()
                && !prestamos.tienePrestamosVencidos(estudiante.id())
                && prestamos.countByUsuarioIdAndEstado(estudiante.id(), EstadoPrestamo.ACTIVO)
                    < MAX_PRESTAMOS_ACTIVOS;
    }
}
