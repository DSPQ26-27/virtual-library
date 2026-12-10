package com.biblioteca.importacion;

import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ImportacionUnitTests {
    @Test
    void pendienteYEnCursoNoEstanTerminadasPeroCompletadaSi() {
        var importacion = new Importacion(ModoImportacion.MANUAL, "catalogo.zip", 7L);
        assertFalse(importacion.terminada());
        importacion.iniciar();
        assertFalse(importacion.terminada());
        importacion.completar(10);
        assertTrue(importacion.terminada());
        assertEquals(10, importacion.getEjemplaresSincronizados());
    }

    @Test
    void cincuentaErroresSeConservanSinResumenAdicional() {
        var importacion = new Importacion(ModoImportacion.MANUAL, "catalogo.zip", 7L);
        var errores = IntStream.rangeClosed(1, 50).mapToObj(i -> "Error " + i).toList();
        importacion.fallar(errores);
        assertEquals(String.join("\n", errores), importacion.getErrores());
        assertTrue(importacion.terminada());
        assertEquals(EstadoImportacion.FALLIDA, importacion.getEstado());
        assertNotNull(importacion.getFinalizadaEn());
    }

    @Test
    void erroresQueSuperanElLimiteSeResumenSinGuardarTodaLaLista() {
        var importacion = new Importacion(ModoImportacion.AUTOMATICA, "catalogo.zip", null);
        var errores = IntStream.rangeClosed(1, 52).mapToObj(i -> "Error " + i).toList();
        importacion.fallar(errores);
        assertEquals(String.join("\n", errores.subList(0, 50)) + "\n… y 2 errores más.", importacion.getErrores());
        assertTrue(importacion.terminada());
    }
}
