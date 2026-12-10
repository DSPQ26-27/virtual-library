package com.biblioteca.catalogo.circulacion;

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
 * Cliente HTTP hacia circulación (servicios.prestamos.url): timeouts cortos (1 s de conexión y 2 s
 * de lectura, la llamada se hace con la transacción de Catálogo abierta) y cabecera X-Internal-Token.
 */
@Configuration
public class CirculacionClientConfig {

    /** Crea el cliente de la API interna de circulación de Préstamos. */
    @Bean
    @ConditionalOnMissingBean(CirculacionClient.class)
    public CirculacionClient circulacionClient(
            @Value("${servicios.prestamos.url}") String url,
            @Value("${servicios.prestamos.timeout-conexion:1s}") Duration timeoutConexion,
            @Value("${servicios.prestamos.timeout-lectura:2s}") Duration timeoutLectura,
            SeguridadProperties seguridad) {
        return crear(url, timeoutConexion, timeoutLectura, seguridad.getInterno().getToken());
    }

    /** Construye el cliente; público para poder probarlo contra un servidor HTTP real. */
    public static CirculacionClient crear(String url, Duration timeoutConexion, Duration timeoutLectura, String token) {
        HttpClient http = HttpClient.newBuilder().connectTimeout(timeoutConexion).build();
        JdkClientHttpRequestFactory fabrica = new JdkClientHttpRequestFactory(http);
        fabrica.setReadTimeout(timeoutLectura);
        RestClient restClient = RestClient.builder()
            .baseUrl(url)
            .requestFactory(fabrica)
            .defaultHeader(InternalTokenFilter.CABECERA, token == null ? "" : token)
            .build();
        return HttpServiceProxyFactory.builderFor(RestClientAdapter.create(restClient)).build()
            .createClient(CirculacionClient.class);
    }
}
