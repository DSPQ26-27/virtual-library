package com.biblioteca.importacion.csv;

import com.biblioteca.importacion.catalogo.LibroImportado;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

/** Mismas validaciones que scripts/importar_catalogo_100k.sql, antes de enviar nada a Catálogo. */
class LectorCatalogoUnitTests {

    @TempDir Path carpeta;

    private List<String> errores(ZipDePrueba zip, int esperados) throws Exception {
        Path archivo = zip.escribir(carpeta);
        return assertThrows(CatalogoNoValidoException.class, () -> new LectorCatalogo(esperados).leer(archivo))
            .getErrores();
    }

    @Test
    void leeLibrosConSusMateriasYConservaElOrden() throws Exception {
        List<LibroImportado> libros = new LectorCatalogo(3).leer(ZipDePrueba.conLibros(3)
            .anadir(LectorCatalogo.RELACIONES, "/books/OL2M,Materia que no está en la lista\n")
            .escribir(carpeta));

        assertEquals(3, libros.size());
        LibroImportado primero = libros.getFirst();
        assertEquals("9000000000001", primero.isbn());
        assertEquals("Libro 1, edición", primero.titulo());
        assertEquals("Descripción con \"comillas\"\ny salto", primero.descripcion());
        assertNull(primero.portadaUrl());
        assertEquals(2001, primero.anioPublicacion());
        assertEquals("/books/OL1M", primero.openlibraryKey());
        assertEquals("/works/OL1W", primero.openlibraryWorkKey());
        assertEquals(List.of("Historia", "Arte, moderno"), primero.materias());
        // Como el JOIN del script: la relación con una materia desconocida se ignora
        assertEquals(List.of("Historia", "Arte, moderno"), libros.get(1).materias());
        assertEquals(List.of("/books/OL1M", "/books/OL2M", "/books/OL3M"),
            libros.stream().map(LibroImportado::openlibraryKey).toList());
    }

    @Test
    void sinComprobarElTotalCuandoNoHayLibrosEsperados() throws Exception {
        assertEquals(5, new LectorCatalogo(0).leer(ZipDePrueba.conLibros(5).escribir(carpeta)).size());
    }

    @Test
    void librosIncompletosOOrigenIncorrecto() throws Exception {
        var zip = ZipDePrueba.conLibros(2).anadir(LectorCatalogo.LIBROS,
            "9000000000101,,Autor,,,,,,/books/OL101M,,OPEN_LIBRARY\n"
            + ",Sin ISBN,Autor,,,,,,/books/OL102M,,OPEN_LIBRARY\n"
            + "9000000000103,Manual,Autor,,,,,,/books/OL103M,,MANUAL\n"
            + "9000000000104,Sin clave,Autor,,,,,,,,OPEN_LIBRARY\n");
        List<String> errores = errores(zip, 0);
        assertEquals(4, errores.size(), errores.toString());
        assertTrue(errores.get(0).contains("falta titulo"), errores.get(0));
        assertTrue(errores.get(1).contains("falta isbn"));
        assertTrue(errores.get(2).contains("origen distinto de OPEN_LIBRARY"));
        assertTrue(errores.get(3).contains("falta openlibrary_key"));
        assertTrue(errores.get(0).startsWith(LectorCatalogo.LIBROS + ", línea "), errores.get(0));
    }

    @Test
    void isbnOClaveRepetidos() throws Exception {
        var zip = ZipDePrueba.conLibros(2).anadir(LectorCatalogo.LIBROS,
            "9000000000001,Otro,Autor,,,,,,/books/OL900M,,OPEN_LIBRARY\n"
            + "9000000000901,Otro,Autor,,,,,,/books/OL1M,,OPEN_LIBRARY\n");
        List<String> errores = errores(zip, 0);
        assertTrue(errores.get(0).contains("ISBN repetido 9000000000001"), errores.toString());
        assertTrue(errores.get(1).contains("clave de Open Library repetida /books/OL1M"), errores.toString());
    }

    @Test
    void totalDistintoDelEsperado() throws Exception {
        assertEquals(List.of("Se esperaban 100000 libros, se obtuvieron 3."), errores(ZipDePrueba.conLibros(3), 100000));
    }

    @Test
    void materiasDeLibrosAusentes() throws Exception {
        var zip = ZipDePrueba.conLibros(2).anadir(LectorCatalogo.RELACIONES,
            "/books/OLX1M,Historia\n/books/OLX2M,Historia\n");
        List<String> errores = errores(zip, 2);
        assertEquals(2, errores.size(), errores.toString());
        assertTrue(errores.get(0).contains("libro ausente (/books/OLX1M)"));
        assertTrue(errores.get(1).contains("2 materias asociadas a libros ausentes"));
    }

    @Test
    void lineasQueHarianFallarElCopy() throws Exception {
        var zip = ZipDePrueba.conLibros(1).anadir(LectorCatalogo.LIBROS,
            "9000000000201,T,A,,,dos mil,,,/books/OL201M,,OPEN_LIBRARY\n"
            + "9000000000202," + "x".repeat(256) + ",A,,,,,,/books/OL202M,,OPEN_LIBRARY\n"
            + "9000000000203,T,A\n")
            .anadir(LectorCatalogo.MATERIAS, "m".repeat(301) + "\n");
        List<String> errores = errores(zip, 0);
        assertEquals(4, errores.size(), errores.toString());
        assertTrue(errores.get(0).contains("anio_publicacion no es un número"));
        assertTrue(errores.get(1).contains("titulo supera 255 caracteres"));
        assertTrue(errores.get(2).contains("se esperaban 11 columnas y hay 3"));
        assertTrue(errores.get(3).contains("la materia supera 300 caracteres"));
    }

    @Test
    void ficherosOCabecerasQueFaltan() throws Exception {
        List<String> errores = errores(ZipDePrueba.conLibros(1).sin(LectorCatalogo.MATERIAS)
            .con(LectorCatalogo.RELACIONES, "clave,materia\n"), 0);
        assertEquals(List.of("Falta materias_import.csv en el ZIP.",
            "libro_materias_import.csv: la cabecera debe ser openlibrary_key,materia_nombre."), errores);
        assertEquals(List.of("No se encuentra el archivo " + carpeta.resolve("no.zip") + "."),
            assertThrows(CatalogoNoValidoException.class,
                () -> new LectorCatalogo(0).leer(carpeta.resolve("no.zip"))).getErrores());
    }

    @Test
    void cabeceraConBomYArchivoQueNoEsUnZip() throws Exception {
        var zip = ZipDePrueba.conLibros(1);
        zip.con(LectorCatalogo.LIBROS, "﻿" + ZipDePrueba.CABECERA_LIBROS + "\n" + ZipDePrueba.fila(1) + "\n");
        assertEquals(1, new LectorCatalogo(1).leer(zip.escribir(carpeta)).size());

        Path roto = carpeta.resolve("roto.zip");
        java.nio.file.Files.writeString(roto, "no es un zip");
        assertTrue(assertThrows(CatalogoNoValidoException.class, () -> new LectorCatalogo(0).leer(roto))
            .getErrores().getFirst().startsWith("No se puede leer el archivo"));
    }
}
