package com.biblioteca.prestamos.prestamo;

import com.biblioteca.prestamos.catalogo.AvisoEstado;
import com.biblioteca.prestamos.catalogo.CatalogoRemoto;
import com.biblioteca.prestamos.espera.SolicitudEsperaRepository;
import com.biblioteca.prestamos.usuarios.ServicioNoDisponibleException;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Publica el outbox de ejemplares en Catálogo (§4.6): cada pocos segundos lee un lote de avisos, lo envía
 * con {@code PUT /internal/ejemplares/estado} y borra lo entregado. Si Catálogo no responde, los avisos
 * se quedan y se reintentan en la siguiente vuelta (Catálogo descarta las versiones repetidas).
 *
 * <p>El borrado toma el bloqueo {@code coordinacion_prestamos}, como las operaciones que escriben en el
 * outbox, y solo borra la fila si su versión es la enviada: si un préstamo la ha cambiado mientras tanto,
 * se queda para el siguiente envío.
 */
@Component
public class OutboxPublicador {

    private static final Logger LOG = LoggerFactory.getLogger(OutboxPublicador.class);

    private final EventoOutboxRepository outbox;
    private final SolicitudEsperaRepository coordinacion;
    private final CatalogoRemoto catalogo;
    private final TransactionTemplate transaccion;
    private final int tamanoLote;

    public OutboxPublicador(EventoOutboxRepository outbox, SolicitudEsperaRepository coordinacion,
            CatalogoRemoto catalogo, PlatformTransactionManager transacciones,
            @Value("${outbox.tamano-lote:500}") int tamanoLote) {
        this.outbox = outbox;
        this.coordinacion = coordinacion;
        this.catalogo = catalogo;
        this.transaccion = new TransactionTemplate(transacciones);
        this.tamanoLote = tamanoLote;
    }

    /** Programado (ver PublicacionOutboxConfig); también se puede llamar directamente en las pruebas. */
    @Scheduled(fixedDelayString = "${outbox.intervalo:3s}", initialDelayString = "${outbox.retraso-inicial:5s}")
    public void publicarProgramado() {
        int enviados;
        do {
            enviados = publicar();
        } while (enviados == tamanoLote);   // vacía el outbox si se ha acumulado (p. ej. tras una caída)
    }

    /** Envía un lote; devuelve cuántos avisos se han entregado (0 si no había o si Catálogo ha fallado). */
    public int publicar() {
        List<EventoOutbox> lote = transaccion.execute(estado ->
            outbox.findPendientes(PageRequest.of(0, tamanoLote)));
        if (lote.isEmpty()) return 0;
        try {
            catalogo.enviarEstados(lote.stream()
                .map(e -> new AvisoEstado(e.getEjemplarId(), e.getEstado(), e.getVersion())).toList());
        } catch (ServicioNoDisponibleException ex) {
            LOG.warn("Catálogo no responde: {} avisos de ejemplares se reintentarán", lote.size());
            return 0;
        }
        transaccion.executeWithoutResult(estado -> {
            coordinacion.bloquearOperaciones();
            lote.forEach(e -> outbox.borrarEnviado(e.getEjemplarId(), e.getVersion()));
        });
        return lote.size();
    }
}
