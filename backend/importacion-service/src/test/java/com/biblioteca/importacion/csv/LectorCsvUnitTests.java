package com.biblioteca.importacion.csv;

import java.io.IOException;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class LectorCsvUnitTests {

    private static List<List<String>> leer(String texto) throws IOException {
        LectorCsv csv = new LectorCsv(new StringReader(texto));
        List<List<String>> registros = new ArrayList<>();
        List<String> registro;
        while ((registro = csv.registro()) != null) registros.add(registro);
        return registros;
    }

    @Test
    void camposSimplesEntreComillasYVacios() throws IOException {
        assertEquals(List.of(List.of("a", "b", "c"), Arrays.asList("1", null, "")),
            leer("a,b,c\n1,,\"\"\n"));
    }

    @Test
    void comillasDoblesComasYSaltosDentroDeUnCampo() throws IOException {
        var registros = leer("\"x, y\",\"dice \"\"hola\"\"\",\"línea 1\nlínea 2\"\r\nfin,\"\"\"Bible\"\"\"");
        assertEquals(List.of("x, y", "dice \"hola\"", "línea 1\nlínea 2"), registros.get(0));
        assertEquals(List.of("fin", "\"Bible\""), registros.get(1));
        assertEquals(2, registros.size());
    }

    @Test
    void cuentaLasLineasYTerminaSinSaltoFinal() throws IOException {
        LectorCsv csv = new LectorCsv(new StringReader("a\n\"b\nc\"\rd"));
        assertEquals(1, csv.linea());
        assertEquals(List.of("a"), csv.registro());
        assertEquals(2, csv.linea());
        assertEquals(List.of("b\nc"), csv.registro());
        assertEquals(4, csv.linea());
        assertEquals(List.of("d"), csv.registro());
        assertNull(csv.registro());
    }

    @Test
    void comillasSinCerrarEsUnError() {
        IOException error = assertThrows(IOException.class, () -> leer("a,\"sin cerrar\n"));
        assertTrue(error.getMessage().contains("Comillas sin cerrar"));
    }
}
