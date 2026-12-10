package com.biblioteca.importacion;

import com.biblioteca.importacion.catalogo.CatalogoRemoto;
import com.biblioteca.importacion.catalogo.ServicioNoDisponibleException;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.mockito.Mockito.*;

/** Modo automático: solo importa si faltan libros, reintenta si Catálogo no responde y no duplica. */
@ExtendWith(MockitoExtension.class)
class ImportacionAutomaticaUnitTests {

    @Mock ImportacionService servicio;
    @Mock CatalogoRemoto catalogo;

    private ImportacionAutomatica automatica(int intentos) {
        return new ImportacionAutomatica(servicio, catalogo, Runnable::run, 100_000, intentos, Duration.ZERO);
    }

    @Test
    void conElCatalogoYaCargadoNoHaceNada() {
        when(catalogo.contarLibros()).thenReturn(100_004L);
        automatica(3).run(null);
        verifyNoInteractions(servicio);
    }

    @Test
    void conMenosLibrosDeLosEsperadosLanzaUnaImportacionAutomatica() {
        when(catalogo.contarLibros()).thenReturn(4L);
        automatica(3).run(null);
        verify(servicio).lanzar(ModoImportacion.AUTOMATICA, null);
    }

    @Test
    void reintentaMientrasCatalogoNoRespondeYDespuesAbandona() {
        when(catalogo.contarLibros()).thenThrow(new ServicioNoDisponibleException("catálogo", null))
            .thenReturn(0L);
        automatica(3).run(null);
        verify(catalogo, times(2)).contarLibros();
        verify(servicio).lanzar(ModoImportacion.AUTOMATICA, null);

        reset(catalogo, servicio);
        when(catalogo.contarLibros()).thenThrow(new ServicioNoDisponibleException("catálogo", null));
        automatica(3).run(null);
        verify(catalogo, times(3)).contarLibros();
        verifyNoInteractions(servicio);
    }

    @Test
    void siYaHayUnaEnCursoNoInsiste() {
        when(catalogo.contarLibros()).thenReturn(0L);
        when(servicio.lanzar(ModoImportacion.AUTOMATICA, null)).thenThrow(new ImportacionEnCursoException());
        automatica(3).run(null);
        verify(servicio, times(1)).lanzar(ModoImportacion.AUTOMATICA, null);
    }
}
