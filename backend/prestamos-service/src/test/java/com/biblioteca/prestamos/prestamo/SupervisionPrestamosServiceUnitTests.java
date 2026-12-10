package com.biblioteca.prestamos.prestamo;

import com.biblioteca.prestamos.catalogo.CatalogoRemoto;
import com.biblioteca.prestamos.pruebas.TransaccionesSinBaseDeDatos;
import com.biblioteca.prestamos.usuarios.UsuarioResumen;
import com.biblioteca.prestamos.usuarios.UsuariosRemotos;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class SupervisionPrestamosServiceUnitTests {
    @Mock PrestamoRepository prestamos;
    @Mock UsuariosRemotos usuarios;
    @Mock CatalogoRemoto catalogo;
    TransaccionesSinBaseDeDatos transacciones;
    SupervisionPrestamosService servicio;

    @BeforeEach
    void preparar() {
        transacciones = new TransaccionesSinBaseDeDatos();
        servicio = new SupervisionPrestamosService(prestamos, usuarios, catalogo, transacciones);
    }

    private PrestamoSupervisadoResponse.Fila fila(long id, long usuario, long libro) {
        return new PrestamoSupervisadoResponse.Fila(id, usuario, libro, id + 100, "EJ-" + id,
            LocalDateTime.of(2020, 1, 1, 10, 0), LocalDateTime.of(2020, 2, 1, 10, 0), null, EstadoPrestamo.ACTIVO);
    }

    @Test
    void consultaPaginaYEnriqueceSoloSusIdsFueraDeLaTransaccion() {
        var solicitud = PageRequest.of(1, 2, Sort.by(Sort.Direction.DESC, "fechaPrestamo").and(Sort.by("id")));
        when(prestamos.supervisar(eq("VENCIDO"), any(), any()))
            .thenReturn(new PageImpl<>(List.of(fila(1, 5, 7), fila(2, 5, 7)), solicitud, 10));
        when(usuarios.resumenes(List.of(5L))).thenAnswer(inv -> {
            assertEquals(1, transacciones.confirmadas(), "La lectura local ya ha terminado");
            return Map.of(5L, new UsuarioResumen(5, "Ana", "ana@example.com"));
        });
        when(catalogo.titulos(List.of(7L))).thenReturn(new CatalogoRemoto.Titulos(Map.of(7L, "Libro"), true));

        var resultado = servicio.consultar(EstadoSupervision.VENCIDO, 1, 2, "fechaPrestamo,desc");

        assertEquals(10, resultado.totalElements());
        assertEquals(5, resultado.totalPages());
        assertEquals(1, resultado.page());
        assertEquals(2, resultado.size());
        assertEquals("Ana", resultado.content().getFirst().estudianteNombre());
        assertEquals("Libro", resultado.content().getFirst().titulo());
        assertEquals(EstadoSupervision.VENCIDO, resultado.content().getFirst().estado());
        assertFalse(resultado.datosIncompletos());
        verify(usuarios).resumenes(List.of(5L));
        verify(catalogo).titulos(List.of(7L));
        ArgumentCaptor<PageRequest> pagina = ArgumentCaptor.forClass(PageRequest.class);
        verify(prestamos).supervisar(eq("VENCIDO"), any(), pagina.capture());
        assertEquals(solicitud, pagina.getValue());
        verifyNoMoreInteractions(prestamos);
    }

    @Test
    void paginaVaciaConservaTotalesSinLlamarAServicios() {
        when(prestamos.supervisar(isNull(), any(), any()))
            .thenReturn(new PageImpl<>(List.of(), PageRequest.of(5, 20), 2));
        var resultado = servicio.consultar(null, 5, 20, "fechaPrestamo,asc");
        assertTrue(resultado.content().isEmpty());
        assertEquals(2, resultado.totalElements());
        assertEquals(1, resultado.totalPages());
        assertEquals(5, resultado.page());
        assertFalse(resultado.datosIncompletos());
        verifyNoInteractions(usuarios, catalogo);
    }

    @Test
    void conservaFilasSiFaltanUsuariosOTitulos() {
        var sinCodigo = new PrestamoSupervisadoResponse.Fila(1L, 5L, 7L, 101L, null,
            LocalDateTime.of(2020, 1, 1, 0, 0), LocalDateTime.of(2020, 2, 1, 0, 0), null, EstadoPrestamo.ACTIVO);
        when(prestamos.supervisar(isNull(), any(), any()))
            .thenReturn(new PageImpl<>(List.of(sinCodigo), PageRequest.of(0, 20), 1));
        when(usuarios.resumenes(List.of(5L))).thenReturn(Map.of());
        when(catalogo.titulos(List.of(7L))).thenReturn(new CatalogoRemoto.Titulos(Map.of(), false));
        var resultado = servicio.consultar(null, 0, 20, "fechaDevolucion,asc");
        assertTrue(resultado.datosIncompletos());
        assertEquals(1, resultado.content().size());
        assertNull(resultado.content().getFirst().estudianteNombre());
        assertNull(resultado.content().getFirst().titulo());
        assertEquals("#101", resultado.content().getFirst().ejemplarCodigo());
    }

    @Test
    void unTituloAusenteSeMarcaIncompletoAunqueCatalogoHayaRespondido() {
        when(prestamos.supervisar(isNull(), any(), any()))
            .thenReturn(new PageImpl<>(List.of(fila(1, 5, 7)), PageRequest.of(0, 20), 1));
        when(usuarios.resumenes(any())).thenReturn(Map.of(5L, new UsuarioResumen(5, "Ana", "ana@example.com")));
        when(catalogo.titulos(any())).thenReturn(new CatalogoRemoto.Titulos(Map.of(), true));
        assertTrue(servicio.consultar(null, 0, 20, "fechaPrestamo,desc").datosIncompletos());
    }

    @Test
    void validaPaginacionYOrdenacionAntesDeConsultar() {
        for (String sort : new String[]{null, "", "id,asc", "fechaPrestamo", "fechaPrestamo,otro", "fechaPrestamo,desc,id"}) {
            assertThrows(SupervisionPrestamosService.ConsultaInvalidaException.class,
                () -> servicio.consultar(null, 0, 20, sort));
        }
        for (int[] limites : new int[][]{{-1, 20}, {0, 0}, {0, 101}, {Integer.MAX_VALUE, 20}}) {
            assertThrows(SupervisionPrestamosService.ConsultaInvalidaException.class,
                () -> servicio.consultar(null, limites[0], limites[1], "fechaPrestamo,desc"));
        }
        verifyNoInteractions(prestamos, usuarios, catalogo);
    }

    @Test
    void clasificaElLimiteExactoYConservaDevueltosAunqueSuFechaHayaPasado() {
        var ahora = LocalDateTime.of(2026, 12, 7, 12, 0);
        assertEquals(EstadoSupervision.ACTIVO, EstadoSupervision.de(EstadoPrestamo.ACTIVO, ahora.plusNanos(1), ahora));
        assertEquals(EstadoSupervision.VENCIDO, EstadoSupervision.de(EstadoPrestamo.ACTIVO, ahora, ahora));
        assertEquals(EstadoSupervision.VENCIDO, EstadoSupervision.de(EstadoPrestamo.ACTIVO, ahora.minusNanos(1), ahora));
        assertEquals(EstadoSupervision.DEVUELTO, EstadoSupervision.de(EstadoPrestamo.DEVUELTO, ahora.minusDays(1), ahora));
        assertThrows(IllegalArgumentException.class, () -> EstadoSupervision.de(EstadoPrestamo.CANCELADO, ahora, ahora));
    }
}
