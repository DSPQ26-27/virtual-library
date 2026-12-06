package com.biblioteca.importacion.catalogo;

/** Catálogo no responde o responde con error: la importación queda FALLIDA (se puede repetir). */
public class ServicioNoDisponibleException extends RuntimeException {

    private final String servicio;

    public ServicioNoDisponibleException(String servicio, Throwable causa) {
        super("El servicio de " + servicio + " no está disponible. Inténtalo de nuevo en unos minutos.", causa);
        this.servicio = servicio;
    }

    public String getServicio() {
        return servicio;
    }
}
