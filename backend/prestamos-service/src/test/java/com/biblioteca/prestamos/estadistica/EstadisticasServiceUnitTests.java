package com.biblioteca.prestamos.estadistica;

import com.biblioteca.prestamos.catalogo.CatalogoRemoto;
import com.biblioteca.prestamos.prestamo.PrestamoRepository;
import com.biblioteca.prestamos.pruebas.TransaccionesSinBaseDeDatos;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageRequest;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class EstadisticasServiceUnitTests {
    @Mock PrestamoRepository prestamos;
    @Mock CatalogoRemoto catalogo;
    TransaccionesSinBaseDeDatos transacciones;
    EstadisticasService servicio;

    @BeforeEach void preparar() {
        transacciones = new TransaccionesSinBaseDeDatos();
        servicio = new EstadisticasService(prestamos, catalogo, transacciones);
    }

    @Test void resumenUsaUnInstanteYTransaccionDeLecturaSinServiciosRemotos() {
        var inicio = LocalDateTime.now().minusSeconds(1);
        var esperado = new ResumenEstadisticasResponse(4_000_000_000L, 3);
        when(prestamos.resumenEstadisticas(any())).thenAnswer(inv -> {
            LocalDateTime instante = inv.getArgument(0);
            assertFalse(instante.isBefore(inicio)); assertFalse(instante.isAfter(LocalDateTime.now()));
            assertEquals(0, instante.getNano() % 1000);
            assertTrue(TransactionSynchronizationManager.isCurrentTransactionReadOnly());
            return esperado;
        });
        assertEquals(esperado, servicio.resumen());
        assertEquals(1, transacciones.confirmadas()); verifyNoInteractions(catalogo);
        verify(prestamos).resumenEstadisticas(any()); verifyNoMoreInteractions(prestamos);
    }

    @Test void rankingLimitaEnSqlYObtieneUnLoteDeTitulosFueraDeLaTransaccion() {
        when(prestamos.librosMasPrestados(PageRequest.of(0, 10))).thenAnswer(inv -> {
            assertTrue(TransactionSynchronizationManager.isCurrentTransactionReadOnly());
            return List.of(new LibrosMasPrestadosResponse.Fila(8L, 5_000_000_000L),
                new LibrosMasPrestadosResponse.Fila(3L, 2));
        });
        when(catalogo.titulos(List.of(8L, 3L))).thenAnswer(inv -> {
            assertEquals(1, transacciones.confirmadas());
            assertFalse(TransactionSynchronizationManager.isActualTransactionActive());
            return new CatalogoRemoto.Titulos(Map.of(8L, "Más prestado", 3L, "Segundo"), true);
        });
        var resultado = servicio.librosMasPrestados();
        assertEquals(List.of(new LibrosMasPrestadosResponse.Libro(8L, "Más prestado", 5_000_000_000L),
            new LibrosMasPrestadosResponse.Libro(3L, "Segundo", 2)), resultado.libros());
        assertFalse(resultado.datosIncompletos());
        verify(catalogo).titulos(List.of(8L, 3L)); verifyNoMoreInteractions(catalogo);
    }

    @Test void sinPrestamosDevuelveVacioSinConsultarCatalogo() {
        when(prestamos.librosMasPrestados(any())).thenReturn(List.of());
        assertEquals(new LibrosMasPrestadosResponse(List.of(), false), servicio.librosMasPrestados());
        verifyNoInteractions(catalogo);
    }

    @ParameterizedTest @ValueSource(booleans = {true, false})
    void conservaElRankingYMarcaIncompletoCuandoFaltanTitulos(boolean catalogoRespondio) {
        when(prestamos.librosMasPrestados(any())).thenReturn(List.of(new LibrosMasPrestadosResponse.Fila(1L, 7)));
        when(catalogo.titulos(List.of(1L))).thenReturn(new CatalogoRemoto.Titulos(Map.of(), catalogoRespondio));
        var resultado = servicio.librosMasPrestados();
        assertEquals(List.of(new LibrosMasPrestadosResponse.Libro(1L, null, 7)), resultado.libros());
        assertTrue(resultado.datosIncompletos());
    }

    @Test void unFalloDeBaseDeDatosNoSeConvierteEnUnRankingVacio() {
        when(prestamos.librosMasPrestados(any())).thenThrow(new IllegalStateException("Base no disponible"));
        assertThrows(IllegalStateException.class, () -> servicio.librosMasPrestados());
        assertEquals(1, transacciones.revertidas()); verifyNoInteractions(catalogo);
    }
}
