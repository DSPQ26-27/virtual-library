package com.biblioteca.prestamos.prestamo;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Registra el estado de una copia en el outbox dentro de la transacción que lo cambia (atómico con el
 * préstamo). Siempre se llama con el bloqueo {@code coordinacion_prestamos} tomado, igual que el borrado
 * del publicador, así que la fila no puede desaparecer entre la lectura y la actualización.
 */
@Component
public class OutboxEjemplares {

    private final EventoOutboxRepository outbox;

    public OutboxEjemplares(EventoOutboxRepository outbox) {
        this.outbox = outbox;
    }

    /** Guarda el estado actual de la copia como aviso pendiente (uno por copia: el último gana). */
    @Transactional(propagation = Propagation.MANDATORY)
    public void registrar(EjemplarCirculacion copia) {
        outbox.findById(copia.getEjemplarId()).ifPresentOrElse(
            evento -> evento.actualizar(copia),
            () -> outbox.save(new EventoOutbox(copia)));
    }
}
