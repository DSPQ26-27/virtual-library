package com.biblioteca.performance;

import io.gatling.javaapi.core.ChainBuilder;
import io.gatling.javaapi.core.Session;
import io.gatling.javaapi.http.HttpRequestActionBuilder;

import static io.gatling.javaapi.core.CoreDsl.*;
import static io.gatling.javaapi.http.HttpDsl.*;

/** Peticiones reales del estudiante; las comprobaciones rechazan tambien los 409 inesperados. */
final class Recorridos {
    private Recorridos() {}
    static ControlEstres control;

    static ChainBuilder actividad() {
        return randomSwitch().on(
            percent(60).then(exec(buscar(), pause(2, 8), detalle(), pause(2, 8))),
            percent(20).then(exec(buscar(), pause(2, 8), detalle(), prestar("Prestar"),
                pause(2, 8), misPrestamos(), group("Mantenimiento").on(devolver("Limpieza devolucion")))),
            percent(10).then(exec(group("Mantenimiento").on(prestar("Preparar devolucion")),
                pause(2, 8), misPrestamos(), renovar(), pause(2, 8), devolver("Devolver"))),
            percent(10).then(exec(esperar(), pause(2, 8), group("Mantenimiento").on(cancelarEspera())))
        );
    }

    static ChainBuilder entrar() {
        return exec(
            peticion("CSRF inicial", http("CSRF inicial").get("/api/auth/csrf")
                .check(status().is(200), jsonPath("$.token").saveAs("csrf"))),
            peticion("Login", http("Login").post("/api/auth/login").header("X-CSRF-TOKEN", "#{csrf}")
                .body(StringBody("{\"email\":\"#{email}\",\"password\":\"#{password}\"}"))
                .check(status().is(200), jsonPath("$.email").is(s -> s.getString("email")), jsonPath("$.roles[0]").is("STUDENT"))),
            peticion("CSRF autenticado", http("CSRF autenticado").get("/api/auth/csrf")
                .check(status().is(200), jsonPath("$.token").saveAs("csrf"))));
    }

    static ChainBuilder buscar() {
        return peticion("Buscar", http("Buscar").get("/api/libros").queryParam("q", "#{textoBusqueda}").queryParam("size", 20)
            .check(status().is(200), jsonPath("$.totalElements").ofInt().gte(1), jsonPath("$.content[0].id").exists()));
    }

    static ChainBuilder detalle() {
        return peticion("Detalle", http("Detalle").get("/api/libros/#{libroId}")
            .check(status().is(200), jsonPath("$.id").is(s -> s.getString("libroId")), jsonPath("$.retirado").is("false")));
    }

    static ChainBuilder misPrestamos() {
        return peticion("Mis prestamos", http("Mis prestamos").get("/api/prestamos/mios")
            .check(status().is(200), jsonPath("$.activos").exists(), jsonPath("$.historial").exists(),
                jsonPath("$.datosIncompletos").is("false")));
    }

    static ChainBuilder prestar(String nombre) {
        return peticion(nombre, http(nombre).post("/api/prestamos").header("X-CSRF-TOKEN", "#{csrf}")
            .body(StringBody("{\"libroId\":#{libroId}}"))
            .check(status().is(201), jsonPath("$.id").saveAs("prestamoId"),
                jsonPath("$.libroId").is(s -> s.getString("libroId")), jsonPath("$.estado").is("ACTIVO"),
                jsonPath("$.datosIncompletos").is("false")));
    }

    static ChainBuilder devolver(String nombre) {
        return peticion(nombre, http(nombre).post("/api/prestamos/#{prestamoId}/devolucion").header("X-CSRF-TOKEN", "#{csrf}")
            .check(status().is(200), jsonPath("$.id").is(s -> s.getString("prestamoId")),
                jsonPath("$.estado").is("DEVUELTO"), jsonPath("$.fechaDevolucion").exists()));
    }

    static ChainBuilder renovar() {
        return peticion("Renovar", http("Renovar").post("/api/prestamos/#{prestamoId}/renovacion").header("X-CSRF-TOKEN", "#{csrf}")
            .check(status().is(200), jsonPath("$.estado").is("ACTIVO"), jsonPath("$.numeroRenovaciones").is("1")));
    }

    static ChainBuilder esperar() {
        return peticion("Espera", http("Espera").post("/api/espera").header("X-CSRF-TOKEN", "#{csrf}")
            .body(StringBody("{\"libroId\":#{libroReservaId}}"))
            .check(status().is(201), jsonPath("$.id").saveAs("solicitudId"),
                jsonPath("$.libroId").is(s -> s.getString("libroReservaId")), jsonPath("$.estado").is("PENDIENTE")));
    }

    static ChainBuilder cancelarEspera() {
        return peticion("Limpieza espera", http("Limpieza espera").post("/api/espera/#{solicitudId}/cancelacion").header("X-CSRF-TOKEN", "#{csrf}")
            .check(status().is(200), jsonPath("$.estado").is("CANCELADA")));
    }

    static ChainBuilder salir() {
        return peticion("Logout", http("Logout").post("/api/auth/logout").header("X-CSRF-TOKEN", "#{csrf}").check(status().is(204)));
    }
    private static ChainBuilder peticion(String nombre, HttpRequestActionBuilder peticion) {
        if (control == null) return exec(peticion);
        // En estres cada peticion tiene su etapa y sus tiempos, incluidos los timeouts.
        return doIf(s -> !s.isFailed()).then(
            exec(s -> s.set("fase", control.fase()).set("inicioPeticion", System.nanoTime()).set("operacion", nombre)
                .removeAll("msPeticion", "codigoHttp")),
            group("#{fase}").on(
                exec(peticion.check(responseTimeInMillis().saveAs("msPeticion"), status().saveAs("codigoHttp"))),
                exec(Recorridos::registrar)));
    }

    private static Session registrar(Session s) {
        long inicio = s.getLong("inicioPeticion");
        int ms = s.contains("msPeticion") ? s.getInt("msPeticion") : (int)((System.nanoTime()-inicio)/1_000_000);
        int codigo = s.contains("codigoHttp") ? s.getInt("codigoHttp") : 0;
        control.registrar(s.getString("operacion"), inicio, ms, codigo, s.isFailed());
        return s;
    }

}
