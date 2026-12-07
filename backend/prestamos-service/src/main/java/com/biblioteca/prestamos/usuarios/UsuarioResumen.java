package com.biblioteca.prestamos.usuarios;

/** Contrato de lectura de POST /internal/usuarios/resumen, propiedad del servicio de Usuarios. */
public record UsuarioResumen(long id, String nombre, String email) {}
