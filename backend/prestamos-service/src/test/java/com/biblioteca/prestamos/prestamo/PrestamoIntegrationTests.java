package com.biblioteca.prestamos.prestamo;

import com.biblioteca.prestamos.PrestamosApplication;
import com.biblioteca.prestamos.catalogo.CatalogoFalso;
import com.biblioteca.prestamos.pruebas.CirculacionDePrueba;
import com.biblioteca.prestamos.pruebas.CirculacionDePrueba.LibroPrueba;
import com.biblioteca.prestamos.usuarios.EstadoUsuario;
import com.biblioteca.prestamos.usuarios.UsuariosFalsos;
import com.jayway.jsonpath.JsonPath;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import jakarta.servlet.http.Cookie;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** POST /api/prestamos con H2 y rollback: préstamo válido, reglas, errores, permisos y concurrencia (Issue #58). */
@SpringBootTest(classes = PrestamosApplication.class)
@ActiveProfiles("test")
@AutoConfigureMockMvc
@Transactional
class PrestamoIntegrationTests {

    @Autowired private MockMvc mvc;
    @Autowired private PrestamoService prestamoService;
    @Autowired private PrestamoRepository prestamos;
    @Autowired private CirculacionDePrueba datos;
    @Autowired private CatalogoFalso catalogoFalso;
    @Autowired private EjemplarCirculacionRepository copias;
    @Autowired private UsuariosFalsos usuarios;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private PlatformTransactionManager transactionManager;
    @Autowired private jakarta.persistence.EntityManager entityManager;
    @Autowired private jakarta.persistence.EntityManagerFactory entityManagerFactory;

    // --- Datos de prueba ---

    private EstadoUsuario estudiante(String email) {
        return usuarios.estudiante();
    }

    /** Libro en el Catálogo simulado con una copia DISPONIBLE en circulación por cada código. */
    private LibroPrueba libro(String titulo, String... codigos) {
        return datos.libro(titulo, codigos);
    }

    private String estadoEjemplar(String codigo) {
        return datos.estado(codigo);
    }

    private EjemplarCirculacion copia(String codigo) {
        return copias.findById(datos.idCopia(codigo)).orElseThrow();
    }

    private long activos(EstadoUsuario usuario) {
        return prestamos.countByUsuarioIdAndEstado(usuario.id(), EstadoPrestamo.ACTIVO);
    }

    // --- Peticiones ---

    private ResultActions pedirConCuerpo(EstadoUsuario estudiante, String cuerpo) throws Exception {
        return mvc.perform(post("/api/prestamos")
            .cookie(usuarios.sesion(estudiante)).with(csrf())
            .contentType(MediaType.APPLICATION_JSON).content(cuerpo));
    }

    private ResultActions pedir(EstadoUsuario estudiante, long libroId) throws Exception {
        return pedirConCuerpo(estudiante, "{\"libroId\": " + libroId + "}");
    }

    // --- A) Préstamo válido ---

    @Test
    void unEstudiantePideUnLibroYSeLePrestaUnEjemplarLibre() throws Exception {
        EstadoUsuario ana = estudiante("prestamos-ana@example.com");
        LibroPrueba libro = libro("Zzprestamos Libro", "EJ-PR-1", "EJ-PR-2");

        String respuesta = pedir(ana, libro.getId())
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.libroId").value(libro.getId()))
            .andExpect(jsonPath("$.titulo").value("Zzprestamos Libro"))
            .andExpect(jsonPath("$.ejemplarCodigo").value("EJ-PR-1"))
            .andExpect(jsonPath("$.estado").value("ACTIVO"))
            .andReturn().getResponse().getContentAsString();

        LocalDateTime inicio = LocalDateTime.parse(JsonPath.read(respuesta, "$.fechaPrestamo"));
        LocalDateTime vencimiento = LocalDateTime.parse(JsonPath.read(respuesta, "$.fechaVencimiento"));
        assertEquals(inicio.plusDays(30), vencimiento);
        assertEquals("PRESTADO", estadoEjemplar("EJ-PR-1"));
        entityManager.flush();
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM outbox_ejemplares WHERE libro_id = ? AND estado = 'PRESTADO' AND version = 1", Integer.class, libro.getId()));
        assertEquals("DISPONIBLE", estadoEjemplar("EJ-PR-2"));
        assertEquals(1, activos(ana));
    }

    @Test
    void cadaPrestamoUsaOtroEjemplarYCuandoNoQuedanDevuelve409() throws Exception {
        LibroPrueba libro = libro("Zzprestamos Dos Copias", "EJ-PR-A", "EJ-PR-B");

        pedir(estudiante("prestamos-ana@example.com"), libro.getId())
            .andExpect(status().isCreated()).andExpect(jsonPath("$.ejemplarCodigo").value("EJ-PR-A"));
        pedir(estudiante("prestamos-luis@example.com"), libro.getId())
            .andExpect(status().isCreated()).andExpect(jsonPath("$.ejemplarCodigo").value("EJ-PR-B"));
        pedir(estudiante("prestamos-marta@example.com"), libro.getId())
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.codigo").value("SIN_EJEMPLARES"))
            .andExpect(jsonPath("$.message").value("No quedan ejemplares disponibles de este libro."));
    }

    // --- B) Reglas de negocio ---

    @Test
    void noSePrestanEjemplaresRetiradosNiPrestados() throws Exception {
        LibroPrueba libro = libro("Zzprestamos Sin Copias Libres", "EJ-PR-RETIRADO", "EJ-PR-PRESTADO");
        datos.retirarCopia(datos.idCopia("EJ-PR-RETIRADO"));
        long prestado = datos.idCopia("EJ-PR-PRESTADO");
        datos.marcarPrestada(prestado);
        jdbc.update("INSERT INTO prestamos (ejemplar_id, usuario_id, fecha_prestamo, fecha_vencimiento, estado) VALUES (?, ?, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP + INTERVAL '30' DAY, 'ACTIVO')", prestado, 999L);

        pedir(estudiante("prestamos-ana@example.com"), libro.getId())
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.codigo").value("SIN_EJEMPLARES"));
    }

    @Test
    void permiteCincoPrestamosYRechazaElSexto() throws Exception {
        EstadoUsuario ana = estudiante("prestamos-ana@example.com");
        for (int i = 1; i <= 5; i++) {
            pedir(ana, libro("Zzprestamos Limite " + i, "EJ-PR-L" + i).getId())
                .andExpect(status().isCreated());
        }
        LibroPrueba sexto = libro("Zzprestamos Limite 6", "EJ-PR-L6");

        pedir(ana, sexto.getId())
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.codigo").value("LIMITE_PRESTAMOS"))
            .andExpect(jsonPath("$.message").value("Has alcanzado el límite de 5 préstamos activos."));

        assertEquals(5, activos(ana));
        assertEquals("DISPONIBLE", estadoEjemplar("EJ-PR-L6"));
    }

    @Test
    void unPrestamoVencidoBloqueaYAlDevolverloSeDesbloquea() throws Exception {
        EstadoUsuario ana = estudiante("prestamos-ana@example.com");
        libro("Zzprestamos Vencido", "EJ-PR-VENCIDO");
        LibroPrueba nuevo = libro("Zzprestamos Nuevo", "EJ-PR-NUEVO");
        long ejemplarVencido = datos.idCopia("EJ-PR-VENCIDO");
        LocalDateTime ahora = LocalDateTime.now();
        jdbc.update("""
            INSERT INTO prestamos (ejemplar_id, usuario_id, fecha_prestamo, fecha_vencimiento, estado)
            VALUES (?, ?, ?, ?, 'ACTIVO')
            """, ejemplarVencido, ana.id(), ahora.minusDays(40), ahora.minusDays(10));

        pedir(ana, nuevo.getId())
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.codigo").value("PRESTAMOS_VENCIDOS"));
        assertEquals("DISPONIBLE", estadoEjemplar("EJ-PR-NUEVO"));

        jdbc.update("UPDATE prestamos SET estado = 'DEVUELTO', fecha_devolucion = ? WHERE ejemplar_id = ?",
            ahora, ejemplarVencido);

        pedir(ana, nuevo.getId()).andExpect(status().isCreated());
    }

    // --- C) Errores de petición ---

    @Test
    void unLibroInexistenteORetiradoDevuelve404() throws Exception {
        EstadoUsuario ana = estudiante("prestamos-ana@example.com");
        LibroPrueba retirado = libro("Zzprestamos Retirado", "EJ-PR-LIBRO-RETIRADO");
        datos.retirarLibro(retirado.id());

        pedir(ana, 999_999_999L)
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.message").value("El libro no existe."));
        pedir(ana, retirado.getId())
            .andExpect(status().isNotFound());
        assertEquals(0, activos(ana));
    }

    @Test
    void losDatosNoValidosDevuelven400() throws Exception {
        EstadoUsuario ana = estudiante("prestamos-ana@example.com");

        pedirConCuerpo(ana, "{}")
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.message").value("Revisa los datos del préstamo."))
            .andExpect(jsonPath("$.errors.libroId").value("Indica el libro que quieres pedir."));
        pedirConCuerpo(ana, "{\"libroId\": -3}")
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.errors.libroId").value("El libro no es válido."));
        pedirConCuerpo(ana, "{\"libroId\": \"abc\"}")
            .andExpect(status().isBadRequest());
    }

    // --- D) Permisos ---

    @Test
    void sinSesionDevuelve401() throws Exception {
        mvc.perform(post("/api/prestamos").with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"libroId\": 1}"))
            .andExpect(status().isUnauthorized());
    }

    @Test
    void sinTokenCsrfDevuelve403() throws Exception {
        EstadoUsuario ana = estudiante("prestamos-ana@example.com");
        LibroPrueba libro = libro("Zzprestamos Csrf", "EJ-PR-CSRF");

        mvc.perform(post("/api/prestamos").cookie(usuarios.sesion(ana))
                .contentType(MediaType.APPLICATION_JSON).content("{\"libroId\": " + libro.getId() + "}"))
            .andExpect(status().isForbidden());
        assertEquals(0, activos(ana));
    }

    @ParameterizedTest
    @ValueSource(strings = {"LIBRARIAN", "ADMIN"})
    void bibliotecariosYAdministradoresNoPuedenPedirPrestamos(String rol) throws Exception {
        LibroPrueba libro = libro("Zzprestamos Personal", "EJ-PR-PERSONAL");

        mvc.perform(post("/api/prestamos").with(user("personal").roles(rol)).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"libroId\": " + libro.getId() + "}"))
            .andExpect(status().isForbidden());
        assertEquals("DISPONIBLE", estadoEjemplar("EJ-PR-PERSONAL"));
    }

    // --- E) Concurrencia ---

    /** Cada hilo espera la señal de salida y devuelve PRESTADO o el código del rechazo. */
    private Callable<String> pedirEnHilo(long usuarioId, long libroId, CountDownLatch salida) {
        return () -> {
            salida.await();
            try {
                prestamoService.prestar(usuarioId, libroId);
                return "PRESTADO";
            } catch (PrestamoRechazadoException ex) {
                return ex.getCodigo();
            }
        };
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void dosEstudiantesALaVezPorElUltimoEjemplarSoloUnoLoConsigue() throws Exception {
        var transaccion = new TransactionTemplate(transactionManager);
        long[] ids = transaccion.execute(estado -> new long[] {
            estudiante("concurrencia-ana@example.com").id(),
            estudiante("concurrencia-luis@example.com").id(),
            libro("Zzprestamos Concurrencia", "EJ-PR-CONCURRENCIA").getId()
        });
        long libroId = ids[2];
        var hilos = Executors.newFixedThreadPool(2);
        try {
            var salida = new CountDownLatch(1);
            var ana = hilos.submit(pedirEnHilo(ids[0], libroId, salida));
            var luis = hilos.submit(pedirEnHilo(ids[1], libroId, salida));
            salida.countDown();

            List<String> resultados = new ArrayList<>(List.of(
                ana.get(10, TimeUnit.SECONDS), luis.get(10, TimeUnit.SECONDS)));
            resultados.sort(null);

            assertEquals(List.of("PRESTADO", "SIN_EJEMPLARES"), resultados);
            assertEquals(1, jdbc.queryForObject("""
                SELECT COUNT(*) FROM prestamos p JOIN ejemplares_circulacion e ON e.ejemplar_id = p.ejemplar_id
                WHERE e.libro_id = ?
                """, Integer.class, libroId));
            assertEquals("PRESTADO", estadoEjemplar("EJ-PR-CONCURRENCIA"));
        } finally {
            hilos.shutdownNow();
            datos.borrar(libroId);
        }
    }

    // --- F) Devolución y consultas propias ---
    // (La disponibilidad en GET /api/libros se prueba en catalogo-service: llega por el outbox.)

    @Test
    void devolverUsaLaIdentidadDeSesionYConservaElHistorial() throws Exception {
        EstadoUsuario propietario = estudiante("devolucion-propietario@example.com");
        EstadoUsuario otro = estudiante("devolucion-otro@example.com");
        LibroPrueba libro = libro("Devolución API", "EJ-DEV-API");
        PrestamoResponse creado = prestamoService.prestar(propietario.id(), libro.getId());
        String ruta = "/api/prestamos/" + creado.id() + "/devolucion";

        mvc.perform(post(ruta).cookie(usuarios.sesion(otro)).with(csrf()))
            .andExpect(status().isNotFound()).andExpect(jsonPath("$.codigo").value("PRESTAMO_NO_ENCONTRADO"));
        mvc.perform(post("/api/prestamos/999999999/devolucion")
            .cookie(usuarios.sesion(propietario)).with(csrf()))
            .andExpect(status().isNotFound()).andExpect(jsonPath("$.codigo").value("PRESTAMO_NO_ENCONTRADO"));
        mvc.perform(post(ruta).cookie(usuarios.sesion(propietario)).with(csrf()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.id").value(creado.id()))
            .andExpect(jsonPath("$.estado").value("DEVUELTO"))
            .andExpect(jsonPath("$.fechaDevolucion").isNotEmpty());
        entityManager.flush();
        assertEquals("DISPONIBLE", estadoEjemplar("EJ-DEV-API"));
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM outbox_ejemplares WHERE ejemplar_id = ? AND estado = 'DISPONIBLE'", Integer.class, datos.idCopia("EJ-DEV-API")));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM prestamos WHERE id = ? AND estado = 'DEVUELTO' AND fecha_devolucion IS NOT NULL", Integer.class, creado.id()));
        mvc.perform(post(ruta).cookie(usuarios.sesion(propietario)).with(csrf()))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.codigo").value("PRESTAMO_YA_DEVUELTO"));
    }

    @Test
    void devolucionExigeSesionRolEstudianteYTokenCsrf() throws Exception {
        String ruta = "/api/prestamos/1/devolucion";
        mvc.perform(post(ruta).with(csrf())).andExpect(status().isUnauthorized());
        for (String rol : List.of("LIBRARIAN", "ADMIN")) {
            mvc.perform(post(ruta).with(user("personal").roles(rol)).with(csrf()))
                .andExpect(status().isForbidden());
        }
        mvc.perform(post(ruta).with(user("estudiante").roles("STUDENT")))
            .andExpect(status().isForbidden());
        mvc.perform(post(ruta).with(user("estudiante").roles("STUDENT")).with(csrf().useInvalidToken()))
            .andExpect(status().isForbidden());
    }

    @Test
    void swaggerDocumentaLaDevolucion() throws Exception {
        mvc.perform(get("/v3/api-docs"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.paths['/api/prestamos/{id}/devolucion'].post.responses['200']").exists())
            .andExpect(jsonPath("$.paths['/api/prestamos/{id}/devolucion'].post.responses['404']").exists())
            .andExpect(jsonPath("$.paths['/api/prestamos/{id}/devolucion'].post.responses['409']").exists());
    }

    @Test
    // Contexto nuevo: with(csrf()) de otras pruebas sustituye el repositorio CSRF real del contexto compartido.
    @DirtiesContext(methodMode = DirtiesContext.MethodMode.BEFORE_METHOD)
    void devolucionAceptaElJwtYElCsrfCreadosPorUsuarios() throws Exception {
        EstadoUsuario propietario = estudiante("devolucion-sesion@example.com");
        LibroPrueba libro = libro("Devolución sesión", "EJ-DEV-SESION");
        PrestamoResponse creado = prestamoService.prestar(propietario.id(), libro.getId());
        // Cookie JWT como la del login de Usuarios y CSRF como el de GET /api/auth/csrf de Usuarios.
        Cookie jwt = usuarios.sesion(propietario);
        var csrf = com.biblioteca.prestamos.usuarios.CsrfComoUsuarios.generar();
        mvc.perform(post("/api/prestamos/" + creado.id() + "/devolucion").cookie(jwt)
            .header("X-CSRF-TOKEN", csrf.cabecera()))
            .andExpect(status().isForbidden());
        mvc.perform(post("/api/prestamos/" + creado.id() + "/devolucion").cookie(jwt, csrf.cookie())
            .header("X-CSRF-TOKEN", "otro-token"))
            .andExpect(status().isForbidden());
        mvc.perform(post("/api/prestamos/" + creado.id() + "/devolucion").cookie(jwt, csrf.cookie())
            .header("X-CSRF-TOKEN", csrf.cabecera()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.estado").value("DEVUELTO"));
    }

    @Test
    void misPrestamosSeparaOrdenaYNoExponeDatosAjenos() throws Exception {
        EstadoUsuario ana = estudiante("mis-prestamos-ana@example.com");
        EstadoUsuario luis = estudiante("mis-prestamos-luis@example.com");
        EstadoUsuario vacio = estudiante("mis-prestamos-vacio@example.com");
        LibroPrueba libro = libro("Libro propio", "EJ-MIOS-1", "EJ-MIOS-2", "EJ-MIOS-3", "EJ-MIOS-4", "EJ-MIOS-5", "EJ-MIOS-6");
        LibroPrueba retirado = libro("Historial retirado", "EJ-MIOS-RET");
        long[] ids = new long[7];
        String[] codigos = {"EJ-MIOS-1", "EJ-MIOS-2", "EJ-MIOS-3", "EJ-MIOS-4", "EJ-MIOS-5", "EJ-MIOS-RET", "EJ-MIOS-6"};
        for (int i = 0; i < codigos.length; i++) {
            ids[i] = prestamos.saveAndFlush(new Prestamo(copia(codigos[i]), i == 4 ? luis.id() : ana.id())).getId();
        }
        LocalDateTime inicio = LocalDateTime.of(2026, 1, 1, 12, 0);
        jdbc.update("UPDATE prestamos SET fecha_prestamo = ?, fecha_vencimiento = ? WHERE id IN (?, ?, ?)",
            inicio, inicio.plusDays(30), ids[0], ids[1], ids[4]);
        jdbc.update("UPDATE prestamos SET fecha_prestamo = ?, fecha_vencimiento = ? WHERE id = ?",
            inicio, inicio.plusDays(20), ids[2]);
        jdbc.update("UPDATE prestamos SET fecha_prestamo = ?, fecha_vencimiento = ?, fecha_devolucion = ?, estado = 'DEVUELTO' WHERE id IN (?, ?)",
            inicio, inicio.plusDays(30), inicio.plusDays(10), ids[3], ids[5]);
        jdbc.update("UPDATE prestamos SET fecha_prestamo = ?, fecha_vencimiento = ?, fecha_devolucion = ?, estado = 'DEVUELTO' WHERE id = ?",
            inicio, inicio.plusDays(30), inicio.plusDays(20), ids[6]);
        datos.retirarLibro(retirado.id()); entityManager.clear();

        mvc.perform(get("/api/prestamos/mios").param("usuarioId", String.valueOf(luis.id()))
                .cookie(usuarios.sesion(ana)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.activos.length()").value(3))
            .andExpect(jsonPath("$.activos[0].id").value(ids[2]))
            .andExpect(jsonPath("$.activos[1].id").value(ids[0]))
            .andExpect(jsonPath("$.activos[2].id").value(ids[1]))
            .andExpect(jsonPath("$.activos[0].libroId").value(libro.getId()))
            .andExpect(jsonPath("$.activos[0].titulo").value("Libro propio"))
            .andExpect(jsonPath("$.activos[0].fechaPrestamo").isNotEmpty())
            .andExpect(jsonPath("$.activos[0].fechaVencimiento").isNotEmpty())
            .andExpect(jsonPath("$.activos[0].fechaDevolucion").doesNotExist())
            .andExpect(jsonPath("$.activos[0].estado").value("ACTIVO"))
            .andExpect(jsonPath("$.historial.length()").value(3))
            .andExpect(jsonPath("$.historial[0].id").value(ids[6]))
            .andExpect(jsonPath("$.historial[1].id").value(ids[3]))
            .andExpect(jsonPath("$.historial[2].id").value(ids[5]))
            .andExpect(jsonPath("$.historial[2].titulo").value("Historial retirado"))
            .andExpect(jsonPath("$.historial[2].fechaDevolucion").isNotEmpty())
            .andExpect(jsonPath("$.historial[2].estado").value("DEVUELTO"))
            .andExpect(jsonPath("$.datosIncompletos").value(false));
        mvc.perform(get("/api/prestamos/mios").cookie(usuarios.sesion(luis)))
            .andExpect(status().isOk()).andExpect(jsonPath("$.activos.length()").value(1))
            .andExpect(jsonPath("$.activos[0].id").value(ids[4])).andExpect(jsonPath("$.historial.length()").value(0));
        mvc.perform(get("/api/prestamos/mios").cookie(usuarios.sesion(vacio)))
            .andExpect(status().isOk()).andExpect(jsonPath("$.activos.length()").value(0))
            .andExpect(jsonPath("$.historial.length()").value(0));
    }

    @Test
    void siCatalogoNoRespondeMisPrestamosSaleSinTituloYConAviso() throws Exception {
        EstadoUsuario ana = estudiante("mis-prestamos-degradado@example.com");
        LibroPrueba libro = libro("Libro sin catálogo", "EJ-MIOS-DEG");
        prestamoService.prestar(ana.id(), libro.getId());
        catalogoFalso.caido(true);
        try {
            mvc.perform(get("/api/prestamos/mios").cookie(usuarios.sesion(ana)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.datosIncompletos").value(true))
                .andExpect(jsonPath("$.activos.length()").value(1))
                .andExpect(jsonPath("$.activos[0].libroId").value(libro.getId()))
                .andExpect(jsonPath("$.activos[0].titulo").doesNotExist());
            // El préstamo se hace igual: el título es lo único que falta
            LibroPrueba otro = libro("Otro sin catálogo", "EJ-MIOS-DEG2");
            pedir(ana, otro.getId()).andExpect(status().isCreated())
                .andExpect(jsonPath("$.titulo").doesNotExist())
                .andExpect(jsonPath("$.datosIncompletos").value(true));
            // Libro inexistente con Catálogo caído: no se puede saber si existe → 503
            pedir(ana, 999_999_998L).andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.codigo").value("SERVICIO_NO_DISPONIBLE"));
        } finally {
            catalogoFalso.caido(false);
        }
    }

    @Test
    void misPrestamosRestringeRolesYEstaDocumentado() throws Exception {
        mvc.perform(get("/api/prestamos/mios")).andExpect(status().isUnauthorized());
        for (String rol : List.of("LIBRARIAN", "ADMIN")) {
            mvc.perform(get("/api/prestamos/mios").with(user("personal").roles(rol))).andExpect(status().isForbidden());
        }
        mvc.perform(get("/v3/api-docs")).andExpect(status().isOk())
            .andExpect(jsonPath("$.paths['/api/prestamos/mios'].get.responses['200']").exists());
    }

    @Test
    void consultaDeVariosPrestamosUsaUnaSolaSentencia() {
        EstadoUsuario ana = estudiante("mis-prestamos-consultas@example.com");
        libro("Libro N1 A", "EJ-N1-A"); libro("Libro N1 B", "EJ-N1-B");
        prestamos.saveAndFlush(new Prestamo(copia("EJ-N1-A"), ana.id()));
        prestamos.saveAndFlush(new Prestamo(copia("EJ-N1-B"), ana.id()));
        entityManager.flush(); entityManager.clear();
        var stats = entityManagerFactory.unwrap(org.hibernate.SessionFactory.class).getStatistics();
        boolean habilitada = stats.isStatisticsEnabled();
        try {
            stats.setStatisticsEnabled(true); stats.clear();
            assertEquals(2, prestamoService.misPrestamos(ana.id()).activos().size());
            assertEquals(1, stats.getPrepareStatementCount());
        } finally { stats.setStatisticsEnabled(habilitada); }
    }
}
