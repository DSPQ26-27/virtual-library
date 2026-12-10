package com.biblioteca.prestamos.aviso;

import com.biblioteca.prestamos.espera.SolicitudEsperaRepository;
import com.biblioteca.prestamos.prestamo.Prestamo;
import com.biblioteca.prestamos.prestamo.PrestamoRepository;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/**
 * Avisos de los estudiantes (US15): consulta, marcado como leído y creación. Los avisos de una
 * operación se guardan en su misma transacción; los de vencimiento los crea una tarea programada.
 */
@Service
public class AvisoService {
    private static final DateTimeFormatter FECHA = DateTimeFormatter.ofPattern("dd/MM/uuuu");
    private final AvisoRepository avisos;
    private final PrestamoRepository prestamos;
    private final SolicitudEsperaRepository coordinacion;

    public AvisoService(AvisoRepository avisos, PrestamoRepository prestamos, SolicitudEsperaRepository coordinacion) {
        this.avisos = avisos; this.prestamos = prestamos; this.coordinacion = coordinacion;
    }

    /** Avisos del estudiante, del más reciente al más antiguo. */
    @Transactional(readOnly = true)
    public List<Aviso> listar(long destinatarioId) {
        return avisos.findByDestinatarioIdOrderByFechaDescIdDesc(destinatarioId);
    }

    /** Marca como leído un aviso propio; 404 si no existe o es de otro estudiante. */
    @Transactional
    public void marcarLeido(long destinatarioId, long id) {
        avisos.findByIdAndDestinatarioId(id, destinatarioId)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "El aviso no existe."))
            .marcarLeido();
    }

    /** Marca como leídos todos los avisos del estudiante. */
    @Transactional
    public void marcarTodosLeidos(long destinatarioId) {
        avisos.marcarTodosLeidos(destinatarioId);
    }

    /** El aviso se confirma o revierte junto con la operación que lo origina. */
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean registrar(Prestamo prestamo, TipoAviso tipo) {
        coordinacion.bloquearOperaciones();
        return guardar(prestamo, tipo, LocalDateTime.now());
    }

    /** Solo activos que vencen después de ahora y dentro de los próximos tres días, ambos en hora local. */
    @Transactional
    public int generarVencimientos(LocalDateTime ahora) {
        // El mismo bloqueo que préstamos, devoluciones y renovaciones, también entre instancias.
        coordinacion.bloquearOperaciones();
        int creados = 0;
        for (Prestamo prestamo : prestamos.proximosAVencer(ahora, ahora.plusDays(3)))
            if (guardar(prestamo, TipoAviso.VENCIMIENTO_PROXIMO, ahora)) creados++;
        return creados;
    }

    private boolean guardar(Prestamo prestamo, TipoAviso tipo, LocalDateTime fecha) {
        String codigo = prestamo.getEjemplar().getCodigo();
        String ejemplar = codigo == null ? "#" + prestamo.getEjemplar().getEjemplarId() : codigo;
        String vence = prestamo.getFechaVencimiento().format(FECHA);
        String mensaje = switch (tipo) {
            case PRESTAMO_REALIZADO -> "Préstamo registrado del ejemplar «" + ejemplar + "». Vence el " + vence + ".";
            case VENCIMIENTO_PROXIMO -> "El préstamo del ejemplar «" + ejemplar + "» vence el " + vence + ".";
            case DEVOLUCION_REALIZADA -> "Devolución registrada del ejemplar «" + ejemplar + "».";
            case RESERVA_DISPONIBLE -> "Tu reserva ya está disponible: se te ha asignado el ejemplar «" + ejemplar + "». Vence el " + vence + ".";
        };
        Aviso aviso = new Aviso(prestamo, tipo, mensaje, fecha);
        if (avisos.existsByClaveEvento(aviso.getClaveEvento())) return false;
        avisos.save(aviso);
        return true;
    }
}
