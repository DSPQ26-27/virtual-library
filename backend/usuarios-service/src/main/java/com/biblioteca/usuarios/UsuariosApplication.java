package com.biblioteca.usuarios;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/** Microservicio de Usuarios: registro, login con JWT en cookie y estado de los usuarios para otros servicios. */
@SpringBootApplication
public class UsuariosApplication {

    /** Arranca el servicio de Usuarios (puerto 8081). */
    public static void main(String[] args) {
        SpringApplication.run(UsuariosApplication.class, args);
    }
}
