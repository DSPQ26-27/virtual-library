package com.biblioteca.comun.seguridad;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class SeguridadComunAutoConfigurationIntegrationTests {

    private final ApplicationContextRunner contexto = new ApplicationContextRunner()
        .withConfiguration(AutoConfigurations.of(SeguridadComunAutoConfiguration.class));

    @Test
    void registraLosComponentesConLasPropiedades() {
        contexto.withPropertyValues("seguridad.jwt.secret=" + Pruebas.SECRETO, "seguridad.jwt.expiracion=15m",
                "seguridad.jwt.cookie=OTRA", "seguridad.interno.token=abc", "seguridad.jwt.cookie-secure=true")
            .run(ctx -> {
                assertThat(ctx).hasSingleBean(JwtService.class).hasSingleBean(CookieJwt.class)
                    .hasSingleBean(TokensRevocados.class).hasSingleBean(RespuestasErrorSeguridad.class)
                    .hasSingleBean(SeguridadComun.class);
                assertThat(ctx.getBean(JwtService.class).expiracion()).isEqualTo(Duration.ofMinutes(15));
                assertThat(ctx.getBean(CookieJwt.class).crear("t").toString())
                    .startsWith("OTRA=t").contains("Secure", "Max-Age=900");
                SeguridadProperties p = ctx.getBean(SeguridadProperties.class);
                assertThat(p.getInterno().getToken()).isEqualTo("abc");
                assertThat(p.getJwt().getEmisor()).isEqualTo("biblioteca-virtual");
            });
    }

    @Test
    void noArrancaSinSecretoValido() {
        contexto.run(ctx -> assertThat(ctx).hasFailed());
        contexto.withPropertyValues("seguridad.jwt.secret=corto").run(ctx -> assertThat(ctx).hasFailed());
    }
}
