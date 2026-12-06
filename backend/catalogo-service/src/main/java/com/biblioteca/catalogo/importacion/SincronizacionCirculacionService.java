package com.biblioteca.catalogo.importacion;

import com.biblioteca.catalogo.circulacion.CirculacionRemota;
import com.biblioteca.catalogo.circulacion.EstadoCirculacion;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * Tras una importación o una migración de datos: da de alta en circulación (Préstamos) cada ejemplar del
 * catálogo, solo los libros que tienen copias. El alta es idempotente (PUT /internal/ejemplares/{id} sin
 * estado: circulación conserva el suyo) y su respuesta refresca la réplica local de estado y versión.
 * Las copias de libros retirados se marcan también como retiradas en circulación.
 *
 * <p>Va por páginas y sin una transacción larga: cada copia se confirma por separado, así que si
 * circulación cae a mitad se puede repetir sin efectos dobles.
 */
@Service
public class SincronizacionCirculacionService {

    static final int PAGINA = 500;

    private record Copia(long id, long libroId, boolean activo, String codigo, boolean libroRetirado) {}

    private final JdbcTemplate jdbc;
    private final CirculacionRemota circulacion;

    public SincronizacionCirculacionService(JdbcTemplate jdbc, CirculacionRemota circulacion) {
        this.jdbc = jdbc;
        this.circulacion = circulacion;
    }

    /** Devuelve cuántos ejemplares se han sincronizado. */
    public int sincronizar() {
        int total = 0;
        long ultimo = 0;
        Set<Long> retirados = new LinkedHashSet<>();
        List<Copia> pagina;
        do {
            pagina = jdbc.query("""
                SELECT e.id, e.libro_id, e.activo, e.codigo, l.retirado FROM ejemplares e
                JOIN libros l ON l.id = e.libro_id WHERE e.id > ? ORDER BY e.id
                """ + " LIMIT " + PAGINA, (fila, n) -> new Copia(fila.getLong(1), fila.getLong(2), fila.getBoolean(3),
                    fila.getString(4), fila.getBoolean(5)), ultimo);
            for (Copia copia : pagina) {
                EstadoCirculacion estado = circulacion.actualizarEjemplar(copia.id(), copia.libroId(), copia.activo(),
                    null, copia.codigo());
                jdbc.update("UPDATE ejemplares SET estado = ?, version_circulacion = ? WHERE id = ? "
                    + "AND version_circulacion <= ?", estado.estado(), estado.version(), copia.id(), estado.version());
                if (copia.libroRetirado()) retirados.add(copia.libroId());
                ultimo = copia.id();
                total++;
            }
        } while (pagina.size() == PAGINA);
        retirados.forEach(circulacion::retirarLibro);
        return total;
    }
}
