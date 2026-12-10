package com.biblioteca.comun.seguridad;

import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;

/**
 * Registra los componentes de seguridad común. Los filtros no se exponen como beans de tipo
 * Filter para que el contenedor no los registre dos veces: se añaden con {@link SeguridadComun#aplicar}.
 */
@AutoConfiguration
@EnableConfigurationProperties(SeguridadProperties.class)
public class SeguridadComunAutoConfiguration {

    /** Servicio de JWT con el secreto de la configuración. */
    @Bean
    @ConditionalOnMissingBean
    public JwtService jwtService(SeguridadProperties properties) {
        return new JwtService(properties);
    }

    /** Gestor de la cookie del JWT. */
    @Bean
    @ConditionalOnMissingBean
    public CookieJwt cookieJwt(SeguridadProperties properties) {
        return new CookieJwt(properties);
    }

    /** Lista de tokens anulados por logout (en memoria). */
    @Bean
    @ConditionalOnMissingBean
    public TokensRevocados tokensRevocados() {
        return new TokensRevocadosEnMemoria();
    }

    /** Respuestas 401/403 comunes. */
    @Bean
    @ConditionalOnMissingBean
    public RespuestasErrorSeguridad respuestasErrorSeguridad() {
        return new RespuestasErrorSeguridad();
    }

    /** Pieza que cada SecurityConfig usa para aplicar la seguridad común. */
    @Bean
    @ConditionalOnMissingBean
    public SeguridadComun seguridadComun(JwtService jwtService, CookieJwt cookieJwt, TokensRevocados revocados,
                                         RespuestasErrorSeguridad errores, SeguridadProperties properties) {
        return new SeguridadComun(new JwtCookieAuthenticationFilter(jwtService, cookieJwt, revocados),
            new InternalTokenFilter(properties.getInterno().getToken(), errores), errores);
    }
}
