package com.biblioteca.prestamos.aviso;

import java.time.LocalDateTime;

/** Datos visibles del aviso propio; no expone destinatario ni clave interna del evento. */
public record AvisoResponse(Long id, Long prestamoId, TipoAviso tipo, String mensaje, LocalDateTime fecha, boolean leido) {
    static AvisoResponse de(Aviso aviso) {
        return new AvisoResponse(aviso.getId(), aviso.getPrestamoId(), aviso.getTipo(),
            aviso.getMensaje(), aviso.getFecha(), aviso.isLeido());
    }
}
