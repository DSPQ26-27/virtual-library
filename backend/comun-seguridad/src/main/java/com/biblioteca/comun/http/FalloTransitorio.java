package com.biblioteca.comun.http;

import java.lang.reflect.Method;
import org.springframework.resilience.retry.MethodRetryPredicate;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientResponseException;

/**
 * Cuándo merece la pena repetir una llamada a otro servicio (#105), para
 * {@code @Retryable(predicate = FalloTransitorio.class)}: solo fallos de transporte (conexión rechazada,
 * nombre desconocido, conexión cortada o timeout, que RestClient lanza como {@link ResourceAccessException})
 * y las respuestas 502, 503 y 504. Nunca un 4xx ni un 500: repetirlos daría el mismo resultado.
 *
 * <p>Recorre la cadena de causas porque los clientes envuelven el error en su propia excepción
 * (ServicioNoDisponibleException). Se usa solo en llamadas idempotentes.
 */
public class FalloTransitorio implements MethodRetryPredicate {

    /** Spring pregunta aquí si debe repetir la llamada que ha fallado. */
    @Override
    public boolean shouldRetry(Method metodo, Throwable error) {
        return esTransitorio(error);
    }

    /** Fallo de red o de tiempo (conexión rechazada, cortada o timeout): sí merece la pena reintentar. */
    public static boolean esTransitorio(Throwable error) {
        for (Throwable causa = error; causa != null; causa = causa.getCause() == causa ? null : causa.getCause()) {
            if (causa instanceof ResourceAccessException) {
                return true;
            }
            if (causa instanceof RestClientResponseException respuesta) {
                int codigo = respuesta.getStatusCode().value();
                return codigo == 502 || codigo == 503 || codigo == 504;
            }
        }
        return false;
    }
}
