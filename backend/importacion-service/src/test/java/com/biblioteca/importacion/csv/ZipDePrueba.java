package com.biblioteca.importacion.csv;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Construye ZIP de catálogo para las pruebas: n libros válidos con dos materias cada uno, editables. */
public final class ZipDePrueba {

    public static final String CABECERA_LIBROS = String.join(",", LectorCatalogo.COLUMNAS_LIBROS);

    private final Map<String, String> ficheros = new LinkedHashMap<>();

    public static ZipDePrueba conLibros(int n) {
        StringBuilder libros = new StringBuilder(CABECERA_LIBROS).append('\n');
        StringBuilder relaciones = new StringBuilder("openlibrary_key,materia_nombre\n");
        for (int i = 1; i <= n; i++) {
            libros.append(fila(i)).append('\n');
            relaciones.append("/books/OL").append(i).append("M,Historia\n");
            relaciones.append("/books/OL").append(i).append("M,\"Arte, moderno\"\n");
        }
        ZipDePrueba zip = new ZipDePrueba();
        zip.ficheros.put(LectorCatalogo.LIBROS, libros.toString());
        zip.ficheros.put(LectorCatalogo.MATERIAS, "nombre\nHistoria\n\"Arte, moderno\"\n\"\"\"Biblia\"\"\"\n");
        zip.ficheros.put(LectorCatalogo.RELACIONES, relaciones.toString());
        return zip;
    }

    public static String fila(int i) {
        return String.format("%013d,\"Libro %d, edición\",Autor %d,Editorial,Historia,2001,\"Descripción con \"\"comillas\"\"\n"
            + "y salto\",,/books/OL%dM,/works/OL%dW,OPEN_LIBRARY", 9_000_000_000_000L + i, i, i, i, i);
    }

    public ZipDePrueba con(String fichero, String contenido) {
        ficheros.put(fichero, contenido);
        return this;
    }

    public ZipDePrueba sin(String fichero) {
        ficheros.remove(fichero);
        return this;
    }

    /** Añade filas al final de un fichero. */
    public ZipDePrueba anadir(String fichero, String filas) {
        ficheros.merge(fichero, filas, String::concat);
        return this;
    }

    public Path escribir(Path carpeta) throws IOException {
        Path zip = Files.createTempFile(carpeta, "catalogo", ".zip");
        try (OutputStream salida = Files.newOutputStream(zip); ZipOutputStream comprimido = new ZipOutputStream(salida)) {
            for (var fichero : ficheros.entrySet()) {
                comprimido.putNextEntry(new ZipEntry(fichero.getKey()));
                comprimido.write(fichero.getValue().getBytes(StandardCharsets.UTF_8));
                comprimido.closeEntry();
            }
        }
        return zip;
    }
}
