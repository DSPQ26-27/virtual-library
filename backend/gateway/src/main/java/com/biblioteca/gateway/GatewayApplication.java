package com.biblioteca.gateway;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/** API Gateway: único punto de entrada del frontend (puerto 8080). */
@SpringBootApplication
public class GatewayApplication {

    /** Arranca el gateway (puerto 8080). */
    public static void main(String[] args) {
        SpringApplication.run(GatewayApplication.class, args);
    }
}
