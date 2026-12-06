package com.biblioteca.prestamos.pruebas;

import com.biblioteca.prestamos.catalogo.CatalogoFalso;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Datos de prueba de prestamos-service: libros en el Catálogo simulado y sus copias en {@code ejemplares_circulacion}
 * (lo que haría el alta de ejemplares desde Catálogo). Las copias nuevas están activas y DISPONIBLES.
 */
@Component
public class CirculacionDePrueba {

    /** Libro de prueba: id en Catálogo y título. {@code getId()} para leerlo como el antiguo Libro. */
    public record LibroPrueba(Long id, String titulo) {
        public Long getId() { return id; }
    }

    private static final AtomicLong IDS = new AtomicLong(800_000);

    private final JdbcTemplate jdbc;
    private final CatalogoFalso catalogo;

    public CirculacionDePrueba(JdbcTemplate jdbc, CatalogoFalso catalogo) {
        this.jdbc = jdbc;
        this.catalogo = catalogo;
    }

    /** Libro con una copia DISPONIBLE por cada código. */
    public LibroPrueba libro(String titulo, String... codigos) {
        long libroId = catalogo.libro(titulo);
        for (String codigo : codigos) copia(libroId, codigo);
        return new LibroPrueba(libroId, titulo);
    }

    /** Copia DISPONIBLE y activa de un libro; devuelve su id. */
    public long copia(long libroId, String codigo) {
        long id = IDS.incrementAndGet();
        jdbc.update("INSERT INTO ejemplares_circulacion (ejemplar_id, libro_id, activo, libro_retirado, estado, "
            + "version, codigo) VALUES (?, ?, TRUE, FALSE, 'DISPONIBLE', 0, ?)", id, libroId, codigo);
        return id;
    }

    public List<Long> copias(long libroId) {
        return jdbc.queryForList("SELECT ejemplar_id FROM ejemplares_circulacion WHERE libro_id = ? ORDER BY ejemplar_id",
            Long.class, libroId);
    }

    public long idCopia(String codigo) {
        return jdbc.queryForObject("SELECT ejemplar_id FROM ejemplares_circulacion WHERE codigo = ?", Long.class, codigo);
    }

    public String estado(String codigo) {
        return jdbc.queryForObject("SELECT estado FROM ejemplares_circulacion WHERE codigo = ?", String.class, codigo);
    }

    public String estado(long ejemplarId) {
        return jdbc.queryForObject("SELECT estado FROM ejemplares_circulacion WHERE ejemplar_id = ?", String.class,
            ejemplarId);
    }

    /** Copia dada de baja en Catálogo (no se presta ni se asigna). */
    public void retirarCopia(long ejemplarId) {
        jdbc.update("UPDATE ejemplares_circulacion SET activo = FALSE WHERE ejemplar_id = ?", ejemplarId);
    }

    /** Copia marcada a mano como PRESTADO por el bibliotecario (no prestable). */
    public void marcarPrestada(long ejemplarId) {
        jdbc.update("UPDATE ejemplares_circulacion SET estado = 'PRESTADO', version = version + 1 WHERE ejemplar_id = ?",
            ejemplarId);
    }

    /** Libro retirado en Catálogo: sus copias dejan de prestarse y de asignarse. */
    public void retirarLibro(long libroId) {
        catalogo.retirar(libroId);
        jdbc.update("UPDATE ejemplares_circulacion SET libro_retirado = TRUE WHERE libro_id = ?", libroId);
    }

    /** Borra las filas de prueba de un libro (préstamos, solicitudes, outbox y copias). */
    public void borrar(long libroId) {
        jdbc.update("DELETE FROM prestamos WHERE ejemplar_id IN (SELECT ejemplar_id FROM ejemplares_circulacion "
            + "WHERE libro_id = ?)", libroId);
        jdbc.update("DELETE FROM solicitudes_espera WHERE libro_id = ?", libroId);
        jdbc.update("DELETE FROM outbox_ejemplares WHERE libro_id = ?", libroId);
        jdbc.update("DELETE FROM ejemplares_circulacion WHERE libro_id = ?", libroId);
    }
}
