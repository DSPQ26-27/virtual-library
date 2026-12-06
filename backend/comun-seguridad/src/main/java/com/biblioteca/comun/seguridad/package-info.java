/**
 * Seguridad común de la Biblioteca Virtual: emisión y validación de JWT (HS256) en cookie,
 * filtro de token interno para {@code /internal/**} y respuestas de error RFC 9457.
 * Los servicios la activan por autoconfiguración y la aplican con {@link com.biblioteca.comun.seguridad.SeguridadComun}.
 */
package com.biblioteca.comun.seguridad;
