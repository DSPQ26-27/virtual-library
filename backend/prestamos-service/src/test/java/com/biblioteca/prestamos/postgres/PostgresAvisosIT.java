package com.biblioteca.prestamos.postgres;

import com.biblioteca.prestamos.aviso.*;
import com.biblioteca.prestamos.prestamo.*;
import com.biblioteca.prestamos.pruebas.CirculacionDePrueba;
import com.biblioteca.prestamos.usuarios.UsuariosFalsos;
import java.time.LocalDateTime;
import java.util.UUID;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;

@PostgresIntegrationTest
class PostgresAvisosIT {
    @Autowired AvisoRepository avisos;
    @Autowired AvisoService generacion;
    @Autowired PrestamoService servicio;
    @Autowired CirculacionDePrueba datos;
    @Autowired UsuariosFalsos usuarios;
    @Autowired JdbcTemplate jdbc;

    @Test @Transactional
    void guardaElAvisoConLosCamposRequeridosYRechazaEventosDuplicados() {
        long libro = datos.libro("Aviso PostgreSQL", UUID.randomUUID().toString()).id();
        long usuario = usuarios.estudiante().id();
        long prestamo = servicio.prestar(usuario, libro).id();
        Aviso aviso = avisos.findAll().stream().filter(a -> a.getPrestamoId().equals(prestamo)).findFirst().orElseThrow();
        assertEquals(usuario, aviso.getDestinatarioId()); assertEquals(TipoAviso.PRESTAMO_REALIZADO, aviso.getTipo());
        assertFalse(aviso.isLeido()); assertNotNull(aviso.getFecha()); assertFalse(aviso.getMensaje().isBlank());
        assertThrows(DataIntegrityViolationException.class, () -> jdbc.update("""
            INSERT INTO avisos (destinatario_id, prestamo_id, tipo, mensaje, clave_evento)
            VALUES (?, ?, 'PRESTAMO_REALIZADO', 'Duplicado', ?)
            """, usuario, prestamo, aviso.getClaveEvento()));
    }

    @Test void dosRevisionesSimultaneasSoloCreanUnAvisoDeVencimiento() throws Exception {
        var ahora = LocalDateTime.of(2090, 1, 1, 12, 0);
        long libro = datos.libro("Aviso concurrente", UUID.randomUUID().toString()).id();
        var pool = Executors.newFixedThreadPool(2);
        try {
            long prestamo = servicio.prestar(usuarios.estudiante().id(), libro).id();
            jdbc.update("UPDATE prestamos SET fecha_vencimiento = ? WHERE id = ?", ahora.plusDays(1), prestamo);
            var salida = new CountDownLatch(1);
            Callable<Integer> revisar = () -> { salida.await(); return generacion.generarVencimientos(ahora); };
            var a = pool.submit(revisar); var b = pool.submit(revisar); salida.countDown();
            assertEquals(1, a.get(15, TimeUnit.SECONDS) + b.get(15, TimeUnit.SECONDS));
            assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM avisos WHERE prestamo_id = ? AND tipo = 'VENCIMIENTO_PROXIMO'", Integer.class, prestamo));
        } finally {
            pool.shutdownNow(); assertTrue(pool.awaitTermination(15, TimeUnit.SECONDS)); datos.borrar(libro);
        }
    }

    @Test @Transactional
    void consultarYMarcarLeidosSoloAfectaAlDestinatarioEnPostgres() {
        long libro = datos.libro("Lectura de avisos", UUID.randomUUID().toString(), UUID.randomUUID().toString()).id();
        long ana = usuarios.estudiante().id(), luis = usuarios.estudiante().id();
        servicio.prestar(ana, libro); servicio.prestar(luis, libro);
        assertEquals(1, generacion.listar(ana).size());
        Aviso ajeno = generacion.listar(luis).getFirst();
        generacion.marcarTodosLeidos(ana); generacion.marcarTodosLeidos(ana);
        assertTrue(generacion.listar(ana).getFirst().isLeido());
        assertFalse(generacion.listar(luis).getFirst().isLeido());
        assertEquals(404, assertThrows(ResponseStatusException.class,
            () -> generacion.marcarLeido(ana, ajeno.getId())).getStatusCode().value());
    }
}
