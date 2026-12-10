package com.biblioteca.performance;

import java.nio.file.Path;
import java.io.IOException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Map;
import java.util.HashSet;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicInteger;

/** Cada visita toma una cuenta y su libro exclusivo; los libera al terminar. */
final class DatosPrueba {
    private final List<Map<String, Object>> cuentas;
    private final ConcurrentLinkedQueue<Map<String, Object>> libres;
    final AtomicInteger enUso = new AtomicInteger();
    final AtomicInteger agotadas = new AtomicInteger();
    final AtomicInteger cuarentena = new AtomicInteger();

    DatosPrueba(Path archivo, String proyecto) {
        this(leer(archivo), proyecto,400);
    }

    DatosPrueba(Path archivo,String proyecto,int esperadas) { this(leer(archivo),proyecto,esperadas); }

    private static List<Map<String, Object>> leer(Path archivo) {
        try {
            return new ObjectMapper().readValue(archivo.toFile(), new TypeReference<>() {});
        } catch (IOException e) {
            throw new IllegalStateException("No se pudieron leer los datos de las visitas.", e);
        }
    }

    DatosPrueba(List<Map<String, Object>> cuentas, String proyecto) { this(cuentas,proyecto,400); }

    DatosPrueba(List<Map<String, Object>> cuentas, String proyecto,int esperadas) {
        var emails = new HashSet<String>();
        var libros = new HashSet<String>();
        if (esperadas<400 || cuentas.size()!=esperadas) throw new IllegalStateException("Se esperan " + esperadas + " cuentas elegibles.");
        for (var c : cuentas) {
            if (!proyecto.equals(c.get("proyectoDocker")) || !emails.add(texto(c, "email"))
                    || !libros.add(texto(c, "libroId")) || texto(c, "password").isBlank()
                    || texto(c, "titulo").isBlank() || texto(c,"textoBusqueda").isBlank() || Long.parseLong(texto(c, "libroId")) <= 0
                    || Long.parseLong(texto(c, "usuarioId")) <= 0
                    || Long.parseLong(texto(c, "libroEsperaId")) <= 0) {
                throw new IllegalStateException("Cuentas duplicadas, incompletas o de otro entorno.");
            }
        }
        this.cuentas = cuentas.stream().map(Map::copyOf).toList();
        this.libres = new ConcurrentLinkedQueue<>(this.cuentas);
    }

    Map<String, Object> tomar() {
        var cuenta = libres.poll();
        if (cuenta == null) agotadas.incrementAndGet();
        else enUso.incrementAndGet();
        return cuenta;
    }

    void devolver(Map<String, Object> cuenta, boolean fallo) {
        enUso.decrementAndGet();
        // Un timeout puede haber dejado un prestamo confirmado: no reutilizar esa cuenta.
        if (fallo) cuarentena.incrementAndGet();
        else libres.add(cuenta);
    }

    Map<String, Object> estudiante(int numero) {
        String email = "estudiante%04d@performance.test".formatted(numero);
        return cuentas.stream().filter(c -> email.equals(c.get("email"))).findFirst().orElseThrow();
    }

    private static String texto(Map<String, Object> c, String clave) {
        if (c.get(clave) == null) throw new IllegalStateException("Falta " + clave);
        return c.get(clave).toString();
    }
}
