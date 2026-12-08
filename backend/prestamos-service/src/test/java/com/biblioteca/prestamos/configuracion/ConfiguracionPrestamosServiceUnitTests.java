package com.biblioteca.prestamos.configuracion;

import java.time.LocalDateTime;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** Reglas del servicio de configuración (US18) sin base de datos: el repositorio es un mock. */
@ExtendWith(MockitoExtension.class)
class ConfiguracionPrestamosServiceUnitTests {

    @Mock ConfiguracionPrestamosRepository repositorio;
    ConfiguracionPrestamosService servicio;
    ConfiguracionPrestamos inicial;

    @BeforeEach
    void preparar() {
        servicio = new ConfiguracionPrestamosService(repositorio);
        inicial = new ConfiguracionPrestamos(30, 5, 2);
    }

    @Test
    void vigenteDevuelveLaFilaUnica() {
        when(repositorio.findById(ConfiguracionPrestamos.ID)).thenReturn(Optional.of(inicial));

        ConfiguracionPrestamos vigente = servicio.vigente();

        assertEquals(30, vigente.getDiasPrestamo());
        assertEquals(5, vigente.getMaxPrestamosActivos());
        assertEquals(2, vigente.getMaxRenovaciones());
        assertNull(vigente.getActualizadoPorId(), "los valores iniciales no tienen autor");
    }

    @Test
    void sinLaFilaEsUnErrorDeInstalacion() {
        when(repositorio.findById(ConfiguracionPrestamos.ID)).thenReturn(Optional.empty());

        IllegalStateException error = assertThrows(IllegalStateException.class, servicio::vigente);
        assertTrue(error.getMessage().contains("V3"));
    }

    @Test
    void actualizarCambiaLasReglasYRegistraQuienYCuando() {
        when(repositorio.findById(ConfiguracionPrestamos.ID)).thenReturn(Optional.of(inicial));
        when(repositorio.save(any())).thenAnswer(invocacion -> invocacion.getArgument(0));
        LocalDateTime antes = LocalDateTime.now();

        ConfiguracionPrestamos nueva = servicio.actualizar(21, 3, 0, 7L, "Ana Admin");

        assertEquals(21, nueva.getDiasPrestamo());
        assertEquals(3, nueva.getMaxPrestamosActivos());
        assertEquals(0, nueva.getMaxRenovaciones());
        assertEquals(7L, nueva.getActualizadoPorId());
        assertEquals("Ana Admin", nueva.getActualizadoPorNombre());
        assertFalse(nueva.getActualizadoEn().isBefore(antes), "la fecha del cambio es la del momento");
        verify(repositorio).save(inicial);
    }

    @Test
    void sinLaFilaNoSeGuardaNada() {
        when(repositorio.findById(ConfiguracionPrestamos.ID)).thenReturn(Optional.empty());

        assertThrows(IllegalStateException.class, () -> servicio.actualizar(21, 3, 1, 7L, "Ana Admin"));
        verify(repositorio, never()).save(any());
    }
}
