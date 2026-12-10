package com.biblioteca.prestamos.prestamo;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class EjemplarCirculacionUnitTests {
    @Test
    void estadoDesconocidoONuloSeRechazaSinCambiarLaCopia() {
        var copia = new EjemplarCirculacion(1L, 2L);
        assertThrows(IllegalArgumentException.class, () -> copia.cambiarEstado("PERDIDO"));
        assertThrows(IllegalArgumentException.class, () -> copia.cambiarEstado(null));
        assertEquals(EjemplarCirculacion.DISPONIBLE, copia.getEstado());
        assertEquals(0, copia.getVersion());
    }

    @Test
    void repetirEstadoOCodigoNuloNoAlteraLaVersionNiElCodigo() {
        var copia = new EjemplarCirculacion(1L, 2L);
        copia.setCodigo("E-1");
        copia.setCodigo(null);
        assertFalse(copia.cambiarEstado(EjemplarCirculacion.DISPONIBLE));
        assertEquals("E-1", copia.getCodigo());
        assertEquals(0, copia.getVersion());
    }

    @Test
    void copiaInactivaPrestadaODeLibroRetiradoNoEsPrestable() {
        var copia = new EjemplarCirculacion(1L, 2L);
        assertTrue(copia.isPrestable());
        copia.setActivo(false);
        assertFalse(copia.isPrestable());
        copia.setActivo(true);
        copia.prestar();
        assertFalse(copia.isPrestable());
        copia.liberar();
        assertTrue(copia.isPrestable());
        copia.retirarLibro();
        assertFalse(copia.isPrestable());
    }
}
