package com.biblioteca.importacion.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.resilience.annotation.EnableResilientMethods;

/**
 * Activa {@code @Retryable} de Spring Framework 7 (#105) para las llamadas idempotentes a otros servicios.
 * No se usa {@code @ConcurrencyLimit}: los timeouts cortos y el pool de hilos de Tomcat ya limitan cuántas
 * peticiones pueden quedarse esperando a un servicio caído.
 */
@Configuration(proxyBeanMethods = false)
@EnableResilientMethods
public class ResilienciaConfig {
}
