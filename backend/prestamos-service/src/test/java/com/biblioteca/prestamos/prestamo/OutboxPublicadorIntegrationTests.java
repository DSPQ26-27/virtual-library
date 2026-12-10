package com.biblioteca.prestamos.prestamo;

import com.biblioteca.prestamos.catalogo.AvisoEstado;
import com.biblioteca.prestamos.catalogo.CatalogoFalso;
import com.biblioteca.prestamos.pruebas.CirculacionDePrueba;
import com.biblioteca.prestamos.usuarios.EstadoUsuario;
import com.biblioteca.prestamos.usuarios.UsuariosFalsos;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Publicación del outbox en Catálogo (sin @Transactional: cada paso confirma de verdad): entrega y borrado,
 * reintento si Catálogo no responde y conservación del aviso si su versión cambia durante el envío.
 */
@SpringBootTest
@ActiveProfiles("test")
class OutboxPublicadorIntegrationTests {

    @Autowired OutboxPublicador publicador;
    @Autowired PrestamoService prestamos;
    @Autowired CatalogoFalso catalogo;
    @Autowired CirculacionDePrueba datos;
    @Autowired UsuariosFalsos usuarios;
    @Autowired JdbcTemplate jdbc;

    private final List<Long> librosCreados = new ArrayList<>();

    @AfterEach
    void limpiar() {
        catalogo.caido(false);
        catalogo.alRecibirAvisos(null);
        catalogo.olvidarAvisos();
        librosCreados.forEach(datos::borrar);
    }

    /** Libro con una copia; devuelve {libroId, ejemplarId}. */
    private long[] libroConUnaCopia() {
        long libro = datos.libro("Outbox publicador").id();
        librosCreados.add(libro);
        return new long[]{libro, datos.copia(libro, "PUB-" + UUID.randomUUID())};
    }

    private Long versionPendiente(long ejemplar) {
        List<Long> versiones = jdbc.queryForList("SELECT version FROM outbox_ejemplares WHERE ejemplar_id = ?",
            Long.class, ejemplar);
        return versiones.isEmpty() ? null : versiones.getFirst();
    }

    @Test
    void entregaLosAvisosYBorraLoEnviado() {
        long[] d = libroConUnaCopia();
        prestamos.prestar(usuarios.estudiante().id(), d[0]);
        assertEquals(1L, versionPendiente(d[1]));

        publicador.publicarProgramado();

        assertTrue(catalogo.avisos().contains(new AvisoEstado(d[1], "PRESTADO", 1)));
        assertNull(versionPendiente(d[1]));
        assertEquals(0, publicador.publicar(), "Nada pendiente: no se llama a Catálogo");
    }

    @Test
    void siCatalogoNoRespondeLosAvisosSeQuedanYSeReintentan() {
        long[] d = libroConUnaCopia();
        prestamos.prestar(usuarios.estudiante().id(), d[0]);
        catalogo.caido(true);

        assertEquals(0, publicador.publicar());
        assertEquals(1L, versionPendiente(d[1]));
        assertFalse(catalogo.avisos().stream().anyMatch(a -> a.ejemplarId() == d[1]));

        catalogo.caido(false);
        publicador.publicarProgramado();
        assertTrue(catalogo.avisos().contains(new AvisoEstado(d[1], "PRESTADO", 1)));
        assertNull(versionPendiente(d[1]));
    }

    @Test
    void unAvisoMasNuevoDuranteElEnvioNoSeBorra() {
        long[] d = libroConUnaCopia();
        EstadoUsuario ana = usuarios.estudiante();
        PrestamoResponse prestamo = prestamos.prestar(ana.id(), d[0]);
        // Mientras Catálogo recibe la versión 1, el estudiante devuelve el libro (versión 2)
        catalogo.alRecibirAvisos(() -> {
            catalogo.alRecibirAvisos(null);
            prestamos.devolver(ana.id(), prestamo.id());
        });

        publicador.publicar();

        assertTrue(catalogo.avisos().contains(new AvisoEstado(d[1], "PRESTADO", 1)));
        assertEquals(2L, versionPendiente(d[1]), "La versión 2 sigue pendiente para el siguiente envío");
        publicador.publicarProgramado();
        assertTrue(catalogo.avisos().contains(new AvisoEstado(d[1], "DISPONIBLE", 2)));
        assertNull(versionPendiente(d[1]));
    }
}
