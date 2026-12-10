package com.biblioteca.importacion.catalogo;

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
 * Cliente HTTP hacia Catálogo (servicios.catalogo.url) con cabecera X-Internal-Token. Conexión de 1 s;
 * la lectura es configurable (por defecto 30 s) porque cada lote es un upsert de miles de libros.
 */
@Configuration
public class CatalogoClientConfig {

    /** Crea el cliente de la API interna de importación de Catálogo. */
    @Bean
    @ConditionalOnMissingBean(CatalogoClient.class)
    public CatalogoClient catalogoClient(
            @Value("${servicios.catalogo.url}") String url,
            @Value("${servicios.catalogo.timeout-conexion:1s}") Duration timeoutConexion,
            @Value("${servicios.catalogo.timeout-lectura:30s}") Duration timeoutLectura,
            SeguridadProperties seguridad) {
        return crear(url, timeoutConexion, timeoutLectura, seguridad.getInterno().getToken());
    }

    /** Construye el cliente; público para poder probarlo contra un servidor HTTP real. */
    public static CatalogoClient crear(String url, Duration timeoutConexion, Duration timeoutLectura, String token) {
        HttpClient http = HttpClient.newBuilder().connectTimeout(timeoutConexion).build();
        JdkClientHttpRequestFactory fabrica = new JdkClientHttpRequestFactory(http);
        fabrica.setReadTimeout(timeoutLectura);
        RestClient restClient = RestClient.builder()
            .baseUrl(url)
            .requestFactory(fabrica)
            .defaultHeader(InternalTokenFilter.CABECERA, token == null ? "" : token)
            .build();
        return HttpServiceProxyFactory.builderFor(RestClientAdapter.create(restClient)).build()
            .createClient(CatalogoClient.class);
    }
}
