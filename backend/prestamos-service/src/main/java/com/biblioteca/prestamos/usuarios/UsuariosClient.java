package com.biblioteca.prestamos.usuarios;

import java.util.List;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.service.annotation.GetExchange;
import org.springframework.web.service.annotation.HttpExchange;
import org.springframework.web.service.annotation.PostExchange;

/** API interna del servicio de Usuarios (cabecera X-Internal-Token, ver UsuariosClientConfig). */
@HttpExchange("/internal/usuarios")
public interface UsuariosClient {

    /** Estado de un usuario; 404 si no existe. */
    @GetExchange("/{id}/estado")
    EstadoUsuario estado(@PathVariable long id);

    /** Estados de varios usuarios en una sola llamada; los ids desconocidos no aparecen. */
    @PostExchange("/estado")
    List<EstadoUsuario> estados(@RequestBody IdsRequest ids);

    /** Nombres y correos para supervisión; los ids desconocidos no aparecen. */
    @PostExchange("/resumen")
    List<UsuarioResumen> resumenes(@RequestBody IdsRequest ids);
}
