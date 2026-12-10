package com.biblioteca.prestamos.espera;

import com.biblioteca.prestamos.catalogo.CatalogoRemoto;
import com.biblioteca.prestamos.catalogo.LibroNoEncontradoException;
import com.biblioteca.prestamos.catalogo.LibroResumen;
import com.biblioteca.prestamos.prestamo.EjemplarCirculacionRepository;
import com.biblioteca.prestamos.usuarios.EstadoUsuario;
import com.biblioteca.prestamos.usuarios.UsuarioNoValidoException;
import com.biblioteca.prestamos.usuarios.UsuariosRemotos;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Lista de espera (US10). Antes de abrir la transacción se piden el estado del estudiante a Usuarios y el
 * libro a Catálogo (404 si no existe o está retirado, 503 si alguno no responde). Dentro, todo es local:
 * bloqueo global, duplicados y copias libres según circulación.
 */
@Service
public class SolicitudEsperaService {

    private final SolicitudEsperaRepository solicitudes;
    private final UsuariosRemotos usuarios;
    private final CatalogoRemoto catalogo;
    private final EjemplarCirculacionRepository circulacion;
    private final TransactionTemplate transaccion;

    public SolicitudEsperaService(SolicitudEsperaRepository solicitudes, UsuariosRemotos usuarios,
            CatalogoRemoto catalogo, EjemplarCirculacionRepository circulacion,
            PlatformTransactionManager transacciones) {
        this.solicitudes = solicitudes;
        this.usuarios = usuarios;
        this.catalogo = catalogo;
        this.circulacion = circulacion;
        this.transaccion = new TransactionTemplate(transacciones);
    }

    /**
     * Apunta al estudiante a la cola de un libro. Fuera de la transacción comprueba al estudiante
     * (Usuarios) y el libro (Catálogo); dentro, con el bloqueo global, rechaza duplicados y libros con
     * copias libres y guarda la solicitud PENDIENTE.
     */
    public SolicitudEsperaResponse apuntarse(Long usuarioId, Long libroId) {
        // Estado del estudiante y libro antes de abrir la transacción (503 si no responden).
        EstadoUsuario estudiante = usuarios.estado(usuarioId).orElseThrow(UsuarioNoValidoException::new);
        LibroResumen libro = catalogo.libro(libroId).filter(l -> !l.retirado())
                .orElseThrow(LibroNoEncontradoException::new);
        SolicitudEspera solicitud = transaccion.execute(estado -> apuntarseEnTransaccion(estudiante, libroId));
        return SolicitudEsperaResponse.from(solicitud, libro.titulo());
    }

    private SolicitudEspera apuntarseEnTransaccion(EstadoUsuario estudiante, Long libroId) {
        long usuarioId = estudiante.id();
        // Mismo bloqueo que los préstamos: serializa altas, préstamos y asignaciones FIFO.
        solicitudes.bloquearOperaciones();

        if (!estudiante.activo()) {
            throw new SolicitudEsperaRechazadaException(
                    "ESTUDIANTE_INACTIVO", "Tu cuenta no está activa.");
        }

        // Retirado entre la consulta a Catálogo y el bloqueo
        if (circulacion.existsByLibroIdAndLibroRetiradoTrue(libroId)) {
            throw new LibroNoEncontradoException();
        }

        if (solicitudes.existsByLibroIdAndUsuarioIdAndEstado(
                libroId, usuarioId, EstadoSolicitudEspera.PENDIENTE)) {
            throw new SolicitudEsperaRechazadaException(
                    "SOLICITUD_DUPLICADA", "Ya estás en la lista de espera de este libro.");
        }

        if (circulacion.hayLibres(libroId)) {
            throw new SolicitudEsperaRechazadaException(
                    "EJEMPLARES_DISPONIBLES", "Hay ejemplares disponibles. Puedes solicitar un préstamo.");
        }

        SolicitudEspera solicitud = new SolicitudEspera(libroId, usuarioId);
        solicitudes.saveAndFlush(solicitud);
        return solicitud;
    }

    /** Lectura local y una sola llamada a Catálogo para los títulos (si no responde, salen sin título). */
    public List<SolicitudEsperaResponse> misSolicitudes(Long usuarioId) {
        List<SolicitudEspera> propias = transaccion.execute(estado ->
                solicitudes.findByUsuarioIdOrderByFechaSolicitudAscIdAsc(usuarioId));
        CatalogoRemoto.Titulos titulos = catalogo.titulos(
                propias.stream().map(SolicitudEspera::getLibroId).distinct().toList());
        return propias.stream()
                .map(solicitud -> SolicitudEsperaResponse.from(solicitud, titulos.de(solicitud.getLibroId())))
                .toList();
    }

    /** Cancela una solicitud propia; si ya tiene un préstamo asignado se rechaza (409). */
    public SolicitudEsperaResponse cancelar(Long usuarioId, Long solicitudId) {
        SolicitudEspera solicitud = transaccion.execute(estado -> cancelarEnTransaccion(usuarioId, solicitudId));
        return SolicitudEsperaResponse.from(solicitud,
                catalogo.titulos(List.of(solicitud.getLibroId())).de(solicitud.getLibroId()));
    }

    private SolicitudEspera cancelarEnTransaccion(Long usuarioId, Long solicitudId) {
        solicitudes.bloquearOperaciones();
        SolicitudEspera solicitud = solicitudes.findByIdAndUsuarioId(solicitudId, usuarioId)
                .orElseThrow(SolicitudEsperaNoEncontradaException::new);
        if (solicitud.getEstado() == EstadoSolicitudEspera.ASIGNADA) {
            throw new SolicitudEsperaRechazadaException(
                    "SOLICITUD_ASIGNADA", "La solicitud ya tiene un préstamo. Consúltalo en Mis préstamos.");
        }
        solicitud.cancelar();
        return solicitud;
    }

}

