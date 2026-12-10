package com.biblioteca.importacion;

import java.time.LocalDateTime;
import java.util.List;

/** Estado de una importación para GET /api/importaciones/{id}. {@code errores}: un motivo por línea. */
public record ImportacionResponse(Long id, EstadoImportacion estado, ModoImportacion modo,
        int filasTotales, int filasProcesadas, int librosInsertados, int librosExistentes,
        int ejemplaresSincronizados, List<String> errores,
        LocalDateTime creadaEn, LocalDateTime iniciadaEn, LocalDateTime finalizadaEn) {

    /** Construye la respuesta a partir de la entidad. */
    public static ImportacionResponse from(Importacion i) {
        List<String> errores = i.getErrores() == null ? List.of() : List.of(i.getErrores().split("\n"));
        return new ImportacionResponse(i.getId(), i.getEstado(), i.getModo(), i.getFilasTotales(),
            i.getFilasProcesadas(), i.getLibrosInsertados(), i.getLibrosExistentes(),
            i.getEjemplaresSincronizados(), errores, i.getCreadaEn(), i.getIniciadaEn(), i.getFinalizadaEn());
    }
}
