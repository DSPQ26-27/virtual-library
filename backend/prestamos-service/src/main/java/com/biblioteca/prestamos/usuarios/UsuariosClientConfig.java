package com.biblioteca.prestamos.usuarios;

import com.biblioteca.comun.seguridad.InternalTokenFilter;
import com.biblioteca.comun.seguridad.SeguridadProperties;
import java.net.http.HttpClient;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.support.RestClientAdapter;
import org.springframework.web.service.invoker.HttpServiceProxyFactory;

/**
 * Cliente HTTP hacia el servicio de Usuarios: URL de servicios.usuarios.url, timeouts cortos
 * (1 s de conexión y 2 s de lectura: la llamada de FIFO se hace con el bloqueo tomado) y la
 * cabecera X-Internal-Token con seguridad.interno.token.
 */
@Configuration
public class UsuariosClientConfig {

    /**
     * Crea el cliente de la API interna de Usuarios (solo si no hay otro, por ejemplo uno falso en pruebas).
     */
    @Bean
    @ConditionalOnMissingBean(UsuariosClient.class)
    public UsuariosClient usuariosClient(
            @Value("${servicios.usuarios.url}") String url,
            @Value("${servicios.usuarios.timeout-conexion:1s}") Duration timeoutConexion,
            @Value("${servicios.usuarios.timeout-lectura:2s}") Duration timeoutLectura,
            SeguridadProperties seguridad) {
        return crear(url, timeoutConexion, timeoutLectura, seguridad.getInterno().getToken());
    }

    /** Construye el cliente; público para poder probarlo contra un servidor HTTP real. */
    public static UsuariosClient crear(String url, Duration timeoutConexion, Duration timeoutLectura, String token) {
        HttpClient http = HttpClient.newBuilder().connectTimeout(timeoutConexion).build();
        JdkClientHttpRequestFactory fabrica = new JdkClientHttpRequestFactory(http);
        fabrica.setReadTimeout(timeoutLectura);
        RestClient restClient = RestClient.builder()
            .baseUrl(url)
            .requestFactory(fabrica)
            .defaultHeader(InternalTokenFilter.CABECERA, token == null ? "" : token)
            .build();
        return HttpServiceProxyFactory.builderFor(RestClientAdapter.create(restClient)).build()
            .createClient(UsuariosClient.class);
    }
}
