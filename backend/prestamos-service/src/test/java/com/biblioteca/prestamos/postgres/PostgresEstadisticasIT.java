package com.biblioteca.prestamos.postgres;

import com.biblioteca.prestamos.estadistica.LibrosMasPrestadosResponse;
import com.biblioteca.prestamos.estadistica.ResumenEstadisticasResponse;
import com.biblioteca.prestamos.prestamo.PrestamoRepository;
import com.biblioteca.prestamos.pruebas.CirculacionDePrueba;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import static org.junit.jupiter.api.Assertions.*;

@PostgresIntegrationTest
@Transactional
class PostgresEstadisticasIT {
    static final LocalDateTime AHORA = LocalDateTime.of(2026, 12, 9, 12, 0);
    @Autowired PrestamoRepository prestamos;
    @Autowired CirculacionDePrueba datos;
    @Autowired JdbcTemplate jdbc;

    @BeforeEach void limpiar() { jdbc.update("DELETE FROM prestamos"); }
    private long copia(long libro) { return datos.copia(libro, "EST-PG-" + UUID.randomUUID()); }
    private void crear(long copia, String estado, LocalDateTime vencimiento) {
        jdbc.update("""
            INSERT INTO prestamos (ejemplar_id, usuario_id, fecha_prestamo, fecha_vencimiento, fecha_devolucion, estado, numero_renovaciones)
            VALUES (?, 100, ?, ?, ?, ?, 2)
            """, copia, AHORA.minusDays(60), vencimiento, estado.equals("DEVUELTO") ? AHORA.minusDays(1) : null, estado);
    }

    @Test void agregaPorLibroYClasificaElLimiteExactoEnPostgres() {
        long a = datos.libro("Estadísticas PostgreSQL A").id(), b = datos.libro("Estadísticas PostgreSQL B").id();
        long primera = copia(a), segunda = copia(a);
        crear(primera, "DEVUELTO", AHORA.minusDays(30));
        crear(primera, "ACTIVO", AHORA.plusNanos(1000));
        crear(segunda, "ACTIVO", AHORA);
        crear(copia(b), "DEVUELTO", AHORA.minusDays(30));
        crear(copia(b), "ACTIVO", AHORA.minusNanos(1000));
        crear(copia(b), "CANCELADO", AHORA.minusDays(1));
        assertEquals(new ResumenEstadisticasResponse(1, 2), prestamos.resumenEstadisticas(AHORA));
        assertEquals(List.of(new LibrosMasPrestadosResponse.Fila(a, 3), new LibrosMasPrestadosResponse.Fila(b, 2)),
            prestamos.librosMasPrestados(PageRequest.of(0, 10)));
    }

    @Test void devuelveCerosSinFilasYLimitaElRankingConEmpatesEnPostgres() {
        assertEquals(new ResumenEstadisticasResponse(0, 0), prestamos.resumenEstadisticas(AHORA));
        assertTrue(prestamos.librosMasPrestados(PageRequest.of(0, 10)).isEmpty());
        var esperados = new ArrayList<LibrosMasPrestadosResponse.Fila>();
        for (int i = 0; i < 12; i++) {
            long libro = datos.libro("Estadística con empate " + i).id();
            crear(copia(libro), "DEVUELTO", AHORA.minusDays(30));
            if (i < 10) esperados.add(new LibrosMasPrestadosResponse.Fila(libro, 1));
        }
        assertEquals(esperados, prestamos.librosMasPrestados(PageRequest.of(0, 10)));
    }
}
