package com.biblioteca.importacion.csv;

import com.biblioteca.importacion.catalogo.LibroImportado;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Lee el ZIP del catálogo (libros_import.csv, materias_import.csv y libro_materias_import.csv) y lo
 * valida con las mismas reglas que scripts/importar_catalogo_100k.sql antes de enviar nada:
 * <ul>
 *   <li>Cada libro tiene isbn, openlibrary_key, título y autor, y origen OPEN_LIBRARY.</li>
 *   <li>Sin ISBN ni claves de Open Library repetidos.</li>
 *   <li>Exactamente los libros esperados (si {@code librosEsperados} &gt; 0).</li>
 *   <li>Ninguna materia asociada a un libro ausente.</li>
 * </ul>
 * Además comprueba lo que en el script haría fallar el COPY: cabeceras, año numérico y longitudes de las
 * columnas. Las relaciones con materias que no están en materias_import.csv se ignoran (como el JOIN del
 * script).
 */
public class LectorCatalogo {

    public static final String LIBROS = "libros_import.csv";
    public static final String MATERIAS = "materias_import.csv";
    public static final String RELACIONES = "libro_materias_import.csv";

    static final List<String> COLUMNAS_LIBROS = List.of("isbn", "titulo", "autor", "editorial", "categoria",
        "anio_publicacion", "descripcion", "portada_url", "openlibrary_key", "openlibrary_work_key", "origen");
    private static final Map<String, Integer> LONGITUDES = Map.of("isbn", 17, "titulo", 255, "autor", 255,
        "editorial", 150, "categoria", 100, "portada_url", 1000, "openlibrary_key", 50,
        "openlibrary_work_key", 50, "origen", 20);
    private static final int MAX_ERRORES = 200;

    private final int librosEsperados;

    public LectorCatalogo(int librosEsperados) {
        this.librosEsperados = librosEsperados;
    }

    /** Lee y valida los tres CSV del ZIP; si algo falla, lanza CatalogoNoValidoException sin enviar nada. */
    public List<LibroImportado> leer(Path zip) {
        if (!Files.isReadable(zip)) {
            throw new CatalogoNoValidoException(List.of("No se encuentra el archivo " + zip + "."));
        }
        try (ZipFile archivo = new ZipFile(zip.toFile(), StandardCharsets.UTF_8)) {
            List<String> errores = new ArrayList<>();
            Map<String, LibroLeido> libros = leerLibros(archivo, errores);
            Set<String> materias = leerMaterias(archivo, errores);
            Map<String, Set<String>> relaciones = leerRelaciones(archivo, libros.keySet(), materias, errores);
            if (librosEsperados > 0 && libros.size() != librosEsperados && errores.isEmpty()) {
                errores.add("Se esperaban " + librosEsperados + " libros, se obtuvieron " + libros.size() + ".");
            }
            if (!errores.isEmpty()) throw new CatalogoNoValidoException(errores);
            List<LibroImportado> resultado = new ArrayList<>(libros.size());
            libros.forEach((clave, l) -> resultado.add(l.conMaterias(
                List.copyOf(relaciones.getOrDefault(clave, Set.of())))));
            return resultado;
        } catch (IOException ex) {
            throw new CatalogoNoValidoException(List.of("No se puede leer el archivo: " + ex.getMessage()));
        }
    }

    private record LibroLeido(Map<String, String> c, Integer anio) {
        LibroImportado conMaterias(List<String> materias) {
            return new LibroImportado(c.get("isbn"), c.get("titulo"), c.get("autor"), c.get("editorial"),
                c.get("categoria"), anio, c.get("descripcion"), c.get("portada_url"), c.get("openlibrary_key"),
                c.get("openlibrary_work_key"), materias);
        }
    }

    private Map<String, LibroLeido> leerLibros(ZipFile archivo, List<String> errores) throws IOException {
        Map<String, LibroLeido> libros = new LinkedHashMap<>();
        Set<String> isbns = new HashSet<>();
        try (Reader lector = abrir(archivo, LIBROS, errores)) {
            if (lector == null) return libros;
            LectorCsv csv = new LectorCsv(lector);
            if (!cabecera(csv, LIBROS, COLUMNAS_LIBROS, errores)) return libros;
            List<String> fila;
            long linea = csv.linea();
            while ((fila = csv.registro()) != null) {
                String donde = LIBROS + ", línea " + linea + ": ";
                linea = csv.linea();
                if (fila.size() != COLUMNAS_LIBROS.size()) {
                    anadir(errores, donde + "se esperaban " + COLUMNAS_LIBROS.size() + " columnas y hay " + fila.size() + ".");
                    continue;
                }
                Map<String, String> c = new HashMap<>();
                for (int i = 0; i < COLUMNAS_LIBROS.size(); i++) c.put(COLUMNAS_LIBROS.get(i), fila.get(i));
                List<String> problemas = new ArrayList<>();
                for (String obligatoria : List.of("isbn", "openlibrary_key", "titulo", "autor")) {
                    if (c.get(obligatoria) == null || c.get(obligatoria).isBlank()) problemas.add("falta " + obligatoria);
                }
                if (!"OPEN_LIBRARY".equals(c.get("origen"))) problemas.add("origen distinto de OPEN_LIBRARY");
                LONGITUDES.forEach((columna, maximo) -> {
                    if (c.get(columna) != null && c.get(columna).length() > maximo) {
                        problemas.add(columna + " supera " + maximo + " caracteres");
                    }
                });
                Integer anio = null;
                if (c.get("anio_publicacion") != null) {
                    try { anio = Integer.valueOf(c.get("anio_publicacion").trim()); }
                    catch (NumberFormatException ex) { problemas.add("anio_publicacion no es un número"); }
                }
                if (c.get("isbn") != null && !isbns.add(c.get("isbn"))) problemas.add("ISBN repetido " + c.get("isbn"));
                String clave = c.get("openlibrary_key");
                if (clave != null && libros.containsKey(clave)) problemas.add("clave de Open Library repetida " + clave);
                if (!problemas.isEmpty()) {
                    anadir(errores, donde + String.join(", ", problemas) + ".");
                    continue;
                }
                libros.put(clave, new LibroLeido(c, anio));
            }
        }
        return libros;
    }

    private Set<String> leerMaterias(ZipFile archivo, List<String> errores) throws IOException {
        Set<String> materias = new HashSet<>();
        try (Reader lector = abrir(archivo, MATERIAS, errores)) {
            if (lector == null) return materias;
            LectorCsv csv = new LectorCsv(lector);
            if (!cabecera(csv, MATERIAS, List.of("nombre"), errores)) return materias;
            List<String> fila;
            while ((fila = csv.registro()) != null) {
                String nombre = fila.getFirst();
                if (nombre == null || nombre.isEmpty()) continue;   // el script también las descarta
                if (nombre.length() > 300) {
                    anadir(errores, MATERIAS + ": la materia supera 300 caracteres: " + nombre.substring(0, 40) + "…");
                    continue;
                }
                materias.add(nombre);
            }
        }
        return materias;
    }

    private Map<String, Set<String>> leerRelaciones(ZipFile archivo, Set<String> libros, Set<String> materias,
            List<String> errores) throws IOException {
        Map<String, Set<String>> relaciones = new HashMap<>();
        try (Reader lector = abrir(archivo, RELACIONES, errores)) {
            if (lector == null) return relaciones;
            LectorCsv csv = new LectorCsv(lector);
            if (!cabecera(csv, RELACIONES, List.of("openlibrary_key", "materia_nombre"), errores)) return relaciones;
            List<String> fila;
            long linea = csv.linea();
            int ausentes = 0;
            while ((fila = csv.registro()) != null) {
                long actual = linea;
                linea = csv.linea();
                String clave = fila.getFirst();
                String materia = fila.size() > 1 ? fila.get(1) : null;
                if (clave == null || !libros.contains(clave)) {
                    if (ausentes++ == 0) {
                        anadir(errores, RELACIONES + ", línea " + actual + ": materia asociada a un libro ausente ("
                            + clave + ").");
                    }
                    continue;
                }
                if (materia != null && materias.contains(materia)) {
                    relaciones.computeIfAbsent(clave, k -> new LinkedHashSet<>()).add(materia);
                }
            }
            if (ausentes > 1) anadir(errores, RELACIONES + ": " + ausentes + " materias asociadas a libros ausentes en total.");
        }
        return relaciones;
    }

    private static Reader abrir(ZipFile archivo, String nombre, List<String> errores) throws IOException {
        ZipEntry entrada = archivo.getEntry(nombre);
        if (entrada == null) {
            errores.add("Falta " + nombre + " en el ZIP.");
            return null;
        }
        InputStream datos = archivo.getInputStream(entrada);
        return new InputStreamReader(datos, StandardCharsets.UTF_8);
    }

    private static boolean cabecera(LectorCsv csv, String nombre, List<String> esperada, List<String> errores)
            throws IOException {
        List<String> cabecera = csv.registro();
        if (cabecera != null && !cabecera.isEmpty() && cabecera.getFirst() != null
                && cabecera.getFirst().startsWith("﻿")) {
            cabecera.set(0, cabecera.getFirst().substring(1));   // BOM de UTF-8
        }
        if (!esperada.equals(cabecera)) {
            errores.add(nombre + ": la cabecera debe ser " + String.join(",", esperada) + ".");
            return false;
        }
        return true;
    }

    private static void anadir(List<String> errores, String error) {
        if (errores.size() < MAX_ERRORES) errores.add(error);
    }
}
