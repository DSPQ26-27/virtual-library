package com.biblioteca.prestamos.prestamo;

import com.biblioteca.prestamos.espera.SolicitudEsperaRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Cambios de la ficha de circulación que pide Catálogo (§4.5): alta, reactivación, retirada y estado
 * manual de un ejemplar, y retirada de un libro. Idempotentes y serializados con préstamos y FIFO por
 * el bloqueo global {@code coordinacion_prestamos}.
 */
@Service
public class CirculacionService {

    public static final String CON_PRESTAMO_ACTIVO = "EJEMPLAR_CON_PRESTAMO_ACTIVO";
    public static final String OTRO_LIBRO = "EJEMPLAR_DE_OTRO_LIBRO";

    /** Estado resultante, para que Catálogo actualice su réplica sin esperar al outbox. */
    public record EstadoCirculacion(long ejemplarId, long libroId, boolean activo, String estado, long version) {
        static EstadoCirculacion de(EjemplarCirculacion copia) {
            return new EstadoCirculacion(copia.getEjemplarId(), copia.getLibroId(), copia.isActivo(),
                copia.getEstado(), copia.getVersion());
        }
    }

    private final EjemplarCirculacionRepository circulacion;
    private final PrestamoRepository prestamos;
    private final SolicitudEsperaRepository coordinacion;
    private final OutboxEjemplares outbox;

    public CirculacionService(EjemplarCirculacionRepository circulacion, PrestamoRepository prestamos,
            SolicitudEsperaRepository coordinacion, OutboxEjemplares outbox) {
        this.circulacion = circulacion;
        this.prestamos = prestamos;
        this.coordinacion = coordinacion;
        this.outbox = outbox;
    }

    /**
     * Crea o actualiza la copia. {@code estadoManual} (opcional) es el estado que fija el bibliotecario:
     * PRESTADO sin préstamo la deja no disponible; DISPONIBLE con un préstamo activo es un conflicto.
     * {@code codigo} (opcional) es la copia del código de la ficha que se muestra en los préstamos.
     */
    @Transactional
    public EstadoCirculacion actualizarEjemplar(long ejemplarId, long libroId, boolean activo, String estadoManual,
            String codigo) {
        coordinacion.bloquearOperaciones();
        EjemplarCirculacion copia = circulacion.findById(ejemplarId).orElse(null);
        if (copia != null && copia.getLibroId() != libroId) {
            throw new CirculacionConflictoException(OTRO_LIBRO, "El ejemplar pertenece a otro libro.");
        }
        boolean conPrestamo = copia != null && prestamos.tienePrestamoActivo(ejemplarId);
        if (conPrestamo && !activo) {
            throw new CirculacionConflictoException(CON_PRESTAMO_ACTIVO,
                "No se puede retirar un ejemplar con un préstamo activo.");
        }
        if (conPrestamo && EjemplarCirculacion.DISPONIBLE.equals(estadoManual)) {
            throw new CirculacionConflictoException(CON_PRESTAMO_ACTIVO,
                "No se puede cambiar el estado de un ejemplar con un préstamo activo.");
        }
        if (copia == null) {
            copia = new EjemplarCirculacion(ejemplarId, libroId);
            copia.cambiarEstado(estadoManual == null ? EjemplarCirculacion.DISPONIBLE : estadoManual);
            if (circulacion.existsByLibroIdAndLibroRetiradoTrue(libroId)) copia.retirarLibro();
            copia.setActivo(activo);
            copia.setCodigo(codigo);
            circulacion.saveAndFlush(copia);
            outbox.registrar(copia);
            return EstadoCirculacion.de(copia);
        }
        copia.setActivo(activo);
        copia.setCodigo(codigo);
        if (estadoManual != null && copia.cambiarEstado(estadoManual)) {
            outbox.registrar(copia);
        }
        return EstadoCirculacion.de(copia);
    }

    /** Marca como retirado el libro en todas sus copias: ya no se prestan ni se asignan. */
    @Transactional
    public int retirarLibro(long libroId) {
        coordinacion.bloquearOperaciones();
        return circulacion.marcarLibroRetirado(libroId);
    }
}
