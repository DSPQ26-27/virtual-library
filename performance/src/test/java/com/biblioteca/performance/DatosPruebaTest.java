package com.biblioteca.performance;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.concurrent.Executors;

import static org.junit.jupiter.api.Assertions.*;

class DatosPruebaTest {
    @TempDir Path temporal;

    private ArrayList<Map<String, Object>> cuentas() {
        var lista = new ArrayList<Map<String, Object>>();
        for (int i = 1; i <= 400; i++) lista.add(new HashMap<>(Map.of(
            "usuarioId", "" + i, "email", "estudiante%04d@performance.test".formatted(i),
            "password", "Prueba123!", "libroId", "" + i, "libroEsperaId", "701",
            "titulo", "Libro " + i, "textoBusqueda", "libro " + i, "proyectoDocker", "proyecto-test")));
        return lista;
    }

    @Test void noEntregaUnaCuentaEnUsoYNoReutilizaUnaQueFallo() {
        var datos = new DatosPrueba(cuentas(), "proyecto-test");
        var ocupadas = new ArrayList<Map<String, Object>>();
        for (int i = 0; i < 400; i++) ocupadas.add(datos.tomar());
        assertEquals(400, new HashSet<>(ocupadas).size());
        assertNull(datos.tomar());
        assertEquals(1, datos.agotadas.get());
        datos.devolver(ocupadas.getFirst(), false);
        assertEquals(ocupadas.getFirst(), datos.tomar());
        datos.devolver(ocupadas.get(1), true);
        assertNull(datos.tomar());
        assertEquals(1, datos.cuarentena.get());
    }

    @Test void rechazaDatosDuplicadosYDeOtraEjecucion() {
        assertThrows(IllegalStateException.class, () -> new DatosPrueba(cuentas(), "otro-proyecto"));
        var duplicadas = cuentas();
        duplicadas.get(1).put("libroId", "1");
        assertThrows(IllegalStateException.class, () -> new DatosPrueba(duplicadas, "proyecto-test"));
    }

    @Test void interpretaElJsonDePowerShellConBomYTitulosEspeciales() throws Exception {
        var archivo = temporal.resolve("casos.json");
        var lista = cuentas();
        lista.getFirst().put("titulo", "Préstamo, con \"comillas\"\ny salto");
        String json = new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(lista);
        Files.writeString(archivo, "\uFEFF" + json);
        var datos = new DatosPrueba(archivo, "proyecto-test");
        assertEquals("Préstamo, con \"comillas\"\ny salto", datos.tomar().get("titulo"));
    }

    @Test void admiteElConjuntoAmpliadoDeCuentasDeEstresSinReutilizarlas() {
        var ampliadas=cuentas();
        for(int i=401;i<=2000;i++) ampliadas.add(new HashMap<>(Map.of(
            "usuarioId",""+i,"email","estudiante%04d@performance.test".formatted(i),"password","Prueba123!",
            "libroId",""+i,"libroEsperaId","701","titulo","Libro "+i,"textoBusqueda","libro "+i,"proyectoDocker","proyecto-test")));
        var datos=new DatosPrueba(ampliadas,"proyecto-test",2000);
        var identidades=new HashSet<String>();
        for(int i=0;i<2000;i++) assertTrue(identidades.add(datos.tomar().get("email").toString()));
        assertNull(datos.tomar());
        assertThrows(IllegalStateException.class,()->new DatosPrueba(cuentas(),"proyecto-test",2000));
    }

    @Test void conservaLaConsultaUnicodeNormalizadaPorPostgreSQL() {
        var lista=cuentas();
        lista.getFirst().put("titulo","İran'ın nükleer programının analizi ve Türkiye");
        lista.getFirst().put("textoBusqueda","iran'ın nükleer programının analizi ve türkiye");
        var cuenta=new DatosPrueba(lista,"proyecto-test").tomar();
        assertTrue(cuenta.get("titulo").toString().toLowerCase(java.util.Locale.ROOT).startsWith("i\u0307"));
        assertTrue(cuenta.get("textoBusqueda").toString().startsWith("iran"));
        assertFalse(cuenta.get("textoBusqueda").toString().contains("\u0307"));
    }

    @Test void rechazaUnArchivoAntiguoSinConsultaValidada() {
        var lista=cuentas(); lista.getFirst().remove("textoBusqueda");
        assertThrows(IllegalStateException.class,()->new DatosPrueba(lista,"proyecto-test"));
    }

    @Test void lasVisitasConcurrentesNoCompartenCuenta() throws Exception {
        var datos = new DatosPrueba(cuentas(), "proyecto-test");
        var enUso = java.util.concurrent.ConcurrentHashMap.<String>newKeySet();
        try (var hilos = Executors.newFixedThreadPool(20)) {
            var tareas = new ArrayList<java.util.concurrent.Future<?>>();
            for (int i=0; i<1000; i++) tareas.add(hilos.submit(() -> {
                var cuenta=datos.tomar();
                assertNotNull(cuenta);
                assertTrue(enUso.add(cuenta.get("email").toString()));
                enUso.remove(cuenta.get("email").toString());
                datos.devolver(cuenta, false);
            }));
            for (var tarea : tareas) tarea.get();
        }
        assertEquals(0, datos.enUso.get());
        assertEquals(0, datos.agotadas.get());
    }
}
