package com.biblioteca.catalogo.importacion;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Upsert idempotente de un lote de libros importados (lógica de scripts/importar_catalogo_100k.sql):
 * <ul>
 *   <li>Un libro ya existente por clave de Open Library o por ISBN (sin guiones ni espacios) no se modifica,
 *       ni sus ejemplares.</li>
 *   <li>Las materias se crean si no existen y las relaciones libro–materia se añaden sin duplicar, también
 *       para los libros que ya existían.</li>
 * </ul>
 * Todo el lote va en una transacción: si falla, no queda nada a medias y se puede repetir.
 */
@Service
public class ImportacionLotesService {

    private final NamedParameterJdbcTemplate jdbc;

    public ImportacionLotesService(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Inserta los libros nuevos del lote con sus materias; los que ya existen no se tocan. */
    @Transactional
    public ResultadoLote importar(List<LibroImportado> lote) {
        if (lote.isEmpty()) return new ResultadoLote(0, 0, 0, 0);
        // El último gana si el lote repite clave (el servicio de importación ya lo ha validado)
        Map<String, LibroImportado> porClave = new LinkedHashMap<>();
        lote.forEach(libro -> porClave.put(libro.openlibraryKey(), libro));

        Map<String, Long> existentes = idsPorClave(porClave.keySet());
        Map<String, Long> porIsbn = idsPorIsbn(porClave.values().stream().map(LibroImportado::isbn).toList());
        List<LibroImportado> nuevos = new ArrayList<>();
        for (LibroImportado libro : porClave.values()) {
            if (existentes.containsKey(libro.openlibraryKey())) continue;
            Long mismoIsbn = porIsbn.get(normalizar(libro.isbn()));
            if (mismoIsbn != null) existentes.put(libro.openlibraryKey(), mismoIsbn);
            else nuevos.add(libro);
        }
        insertar(nuevos);
        Map<String, Long> ids = new HashMap<>(existentes);
        ids.putAll(idsPorClave(nuevos.stream().map(LibroImportado::openlibraryKey).toList()));

        Set<String> nombres = new LinkedHashSet<>();
        porClave.values().forEach(libro -> nombres.addAll(libro.materias()));
        int materiasNuevas = crearMaterias(nombres);
        int relaciones = relacionar(porClave.values(), ids, idsMaterias(nombres));
        return new ResultadoLote(nuevos.size(), porClave.size() - nuevos.size(), materiasNuevas, relaciones);
    }

    /** Número de libros del catálogo (el modo automático solo importa si faltan). */
    @Transactional(readOnly = true)
    public long contarLibros() {
        Long total = jdbc.getJdbcTemplate().queryForObject("SELECT count(*) FROM libros", Long.class);
        return total == null ? 0 : total;
    }

    private Map<String, Long> idsPorClave(Collection<String> claves) {
        Map<String, Long> ids = new HashMap<>();
        if (claves.isEmpty()) return ids;
        jdbc.query("SELECT id, openlibrary_key FROM libros WHERE openlibrary_key IN (:claves)",
            Map.of("claves", claves), fila -> { ids.put(fila.getString(2), fila.getLong(1)); });
        return ids;
    }

    /**
     * ISBN ya registrados, normalizados a solo dígitos. Los del lote vienen sin guiones; los dados de alta a
     * mano pueden tenerlos, así que también se comparan los ISBN existentes que contienen guiones o espacios.
     */
    private Map<String, Long> idsPorIsbn(Collection<String> isbns) {
        Map<String, Long> ids = new HashMap<>();
        Set<String> buscados = new HashSet<>();
        isbns.forEach(isbn -> buscados.add(normalizar(isbn)));
        jdbc.query("SELECT id, isbn FROM libros WHERE isbn IN (:isbns) OR isbn LIKE '%-%' OR isbn LIKE '% %' "
                + "ORDER BY id", Map.of("isbns", isbns), fila -> {
            String normalizado = normalizar(fila.getString(2));
            if (buscados.contains(normalizado)) ids.putIfAbsent(normalizado, fila.getLong(1));
        });
        return ids;
    }

    private void insertar(List<LibroImportado> nuevos) {
        if (nuevos.isEmpty()) return;
        SqlParameterSource[] filas = nuevos.stream().map(l -> new MapSqlParameterSource()
            .addValue("isbn", l.isbn()).addValue("titulo", l.titulo()).addValue("autor", l.autor())
            .addValue("editorial", l.editorial()).addValue("categoria", l.categoria())
            .addValue("anio", l.anioPublicacion()).addValue("descripcion", l.descripcion())
            .addValue("portada", l.portadaUrl()).addValue("clave", l.openlibraryKey())
            .addValue("obra", l.openlibraryWorkKey())).toArray(SqlParameterSource[]::new);
        jdbc.batchUpdate("""
            INSERT INTO libros (isbn, titulo, autor, editorial, categoria, anio_publicacion, descripcion,
                                portada_url, openlibrary_key, openlibrary_work_key, origen)
            VALUES (:isbn, :titulo, :autor, :editorial, :categoria, :anio, :descripcion, :portada, :clave,
                    :obra, 'OPEN_LIBRARY')
            """, filas);
    }

    private int crearMaterias(Set<String> nombres) {
        if (nombres.isEmpty()) return 0;
        Set<String> nuevas = new LinkedHashSet<>(nombres);
        nuevas.removeAll(idsMaterias(nombres).keySet());
        if (nuevas.isEmpty()) return 0;
        jdbc.batchUpdate("INSERT INTO materias (nombre) VALUES (:nombre)", nuevas.stream()
            .map(nombre -> new MapSqlParameterSource("nombre", nombre)).toArray(SqlParameterSource[]::new));
        return nuevas.size();
    }

    private Map<String, Long> idsMaterias(Set<String> nombres) {
        Map<String, Long> ids = new HashMap<>();
        if (nombres.isEmpty()) return ids;
        jdbc.query("SELECT id, nombre FROM materias WHERE nombre IN (:nombres)", Map.of("nombres", nombres),
            fila -> { ids.put(fila.getString(2), fila.getLong(1)); });
        return ids;
    }

    private int relacionar(Collection<LibroImportado> libros, Map<String, Long> idsLibros, Map<String, Long> idsMaterias) {
        Set<List<Long>> pares = new LinkedHashSet<>();
        for (LibroImportado libro : libros) {
            Long libroId = idsLibros.get(libro.openlibraryKey());
            for (String materia : libro.materias()) pares.add(List.of(libroId, idsMaterias.get(materia)));
        }
        if (pares.isEmpty()) return 0;
        Set<List<Long>> existentes = new HashSet<>();
        jdbc.query("SELECT libro_id, materia_id FROM libro_materias WHERE libro_id IN (:libros)",
            Map.of("libros", new HashSet<>(idsLibros.values())),
            fila -> { existentes.add(List.of(fila.getLong(1), fila.getLong(2))); });
        pares.removeAll(existentes);
        if (pares.isEmpty()) return 0;
        jdbc.batchUpdate("INSERT INTO libro_materias (libro_id, materia_id) VALUES (:libro, :materia)", pares.stream()
            .map(par -> new MapSqlParameterSource().addValue("libro", par.get(0)).addValue("materia", par.get(1)))
            .toArray(SqlParameterSource[]::new));
        return pares.size();
    }

    static String normalizar(String isbn) {
        return isbn == null ? "" : isbn.replaceAll("[^0-9]", "");
    }
}
