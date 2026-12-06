package com.biblioteca.catalogo.circulacion;

/** Un servicio del que depende la operación no responde o responde con error: 503 y sin cambios. */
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
