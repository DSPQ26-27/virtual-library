package com.biblioteca.backend.espera;

import com.biblioteca.backend.catalogo.EjemplarRepository;
import com.biblioteca.backend.catalogo.Libro;
import com.biblioteca.backend.catalogo.LibroNoEncontradoException;
import com.biblioteca.backend.catalogo.LibroRepository;
import com.biblioteca.backend.usuarios.EstadoUsuario;
import com.biblioteca.backend.usuarios.UsuarioNoValidoException;
import com.biblioteca.backend.usuarios.UsuariosRemotos;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class SolicitudEsperaService {

    private final SolicitudEsperaRepository solicitudes;
    private final UsuariosRemotos usuarios;
    private final LibroRepository libros;
    private final EjemplarRepository ejemplares;
    private final TransactionTemplate transaccion;

    public SolicitudEsperaService(SolicitudEsperaRepository solicitudes, UsuariosRemotos usuarios,
            LibroRepository libros, EjemplarRepository ejemplares, PlatformTransactionManager transacciones) {
        this.solicitudes = solicitudes;
        this.usuarios = usuarios;
        this.libros = libros;
        this.ejemplares = ejemplares;
        this.transaccion = new TransactionTemplate(transacciones);
    }

    public SolicitudEsperaResponse apuntarse(Long usuarioId, Long libroId) {
        // Estado del estudiante antes de abrir la transacción (503 si Usuarios no responde).
        EstadoUsuario estudiante = usuarios.estado(usuarioId).orElseThrow(UsuarioNoValidoException::new);
        return transaccion.execute(estado -> apuntarseEnTransaccion(estudiante, libroId));
    }

    private SolicitudEsperaResponse apuntarseEnTransaccion(EstadoUsuario estudiante, Long libroId) {
        long usuarioId = estudiante.id();
        // Mismo orden de bloqueo que los préstamos: primero el global y después el libro.
        solicitudes.bloquearOperaciones();

        if (!estudiante.activo()) {
            throw new SolicitudEsperaRechazadaException(
                    "ESTUDIANTE_INACTIVO", "Tu cuenta no está activa.");
        }

        Libro libro = libros.findParaPrestamo(libroId)
                .orElseThrow(LibroNoEncontradoException::new);

        if (solicitudes.existsByLibroIdAndUsuarioIdAndEstado(
                libroId, usuarioId, EstadoSolicitudEspera.PENDIENTE)) {
            throw new SolicitudEsperaRechazadaException(
                    "SOLICITUD_DUPLICADA", "Ya estás en la lista de espera de este libro.");
        }

        if (!ejemplares.findPrestables(libroId).isEmpty()) {
            throw new SolicitudEsperaRechazadaException(
                    "EJEMPLARES_DISPONIBLES", "Hay ejemplares disponibles. Puedes solicitar un préstamo.");
        }

        SolicitudEspera solicitud = new SolicitudEspera(libro, usuarioId);
        solicitudes.saveAndFlush(solicitud);
        return SolicitudEsperaResponse.from(solicitud);
    }

    @Transactional(readOnly = true)
    public List<SolicitudEsperaResponse> misSolicitudes(Long usuarioId) {
        return solicitudes.findByUsuarioIdOrderByFechaSolicitudAscIdAsc(usuarioId)
                .stream()
                .map(SolicitudEsperaResponse::from)
                .toList();
    }

    @Transactional
    public SolicitudEsperaResponse cancelar(Long usuarioId, Long solicitudId) {
        solicitudes.bloquearOperaciones();
        SolicitudEspera solicitud = solicitudes.findByIdAndUsuarioId(solicitudId, usuarioId)
                .orElseThrow(SolicitudEsperaNoEncontradaException::new);
        if (solicitud.getEstado() == EstadoSolicitudEspera.ASIGNADA) {
            throw new SolicitudEsperaRechazadaException(
                    "SOLICITUD_ASIGNADA", "La solicitud ya tiene un préstamo. Consúltalo en Mis préstamos.");
        }
        solicitud.cancelar();
        return SolicitudEsperaResponse.from(solicitud);
    }

}

