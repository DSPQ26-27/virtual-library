package com.biblioteca.usuarios.admin;

import com.biblioteca.usuarios.usuario.*;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/**
 * Lógica de la administración de usuarios: búsqueda, activación y cambio de rol, comprobando que
 * quien actúa sigue siendo un administrador activo.
 */
@Service
@Transactional(readOnly = true)
public class AdministracionUsuariosService {
    public record Cuenta(Long id, String nombre, String email, String rol, boolean activo) {
        static Cuenta de(Usuario u) {
            return new Cuenta(u.getId(), u.getNombre(), u.getEmail(), Roles.canonico(u.getRol()).orElse(u.getRol()), u.isActivo());
        }
    }
    private final UsuarioRepository usuarios;
    public AdministracionUsuariosService(UsuarioRepository usuarios) { this.usuarios = usuarios; }

    /** Búsqueda paginada por nombre o correo; 400 si la página o el tamaño no son válidos. */
    public Page<Cuenta> listar(long actor, String q, int page, int size) {
        exigirAdmin(usuarios.findById(actor).orElse(null));
        if (page < 0 || size < 1 || size > 100 || (long) page * size > Integer.MAX_VALUE || q.length() > 254)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Búsqueda o paginación no válida.");
        return usuarios.buscarAdministracion(q.trim().toLowerCase(Locale.ROOT),
            PageRequest.of(page, size, Sort.by("nombre", "id"))).map(Cuenta::de);
    }

    /** Activa o desactiva una cuenta; nadie puede desactivar la suya. */
    @Transactional
    public Cuenta estado(long actor, long id, boolean activo) {
        Usuario u = cuentaBloqueada(actor, id);
        if (actor == id && !activo)
            throw new ResponseStatusException(HttpStatus.CONFLICT, "No puedes desactivar tu propia cuenta.");
        u.setActivo(activo);
        return Cuenta.de(u);
    }

    /** Cambia el rol de una cuenta; un administrador no puede quitarse el suyo. */
    @Transactional
    public Cuenta rol(long actor, long id, String rol) {
        Usuario u = cuentaBloqueada(actor, id);
        String normalizado = Roles.canonico(rol).orElseThrow(() ->
            new ResponseStatusException(HttpStatus.BAD_REQUEST, "Rol no válido: usa STUDENT, LIBRARIAN o ADMIN."));
        if (actor == id && !normalizado.equals("ADMIN"))
            throw new ResponseStatusException(HttpStatus.CONFLICT, "No puedes quitarte tu propio rol de administrador.");
        u.setRol(normalizado);
        return Cuenta.de(u);
    }

    private Usuario cuentaBloqueada(long actor, long id) {
        var cuentas = usuarios.bloquearPorIds(List.of(actor, id)).stream()
            .collect(Collectors.toMap(Usuario::getId, Function.identity()));
        exigirAdmin(cuentas.get(actor)); // Estado actual de la cuenta, no solo el rol incluido en el JWT.
        Usuario cuenta = cuentas.get(id);
        if (cuenta == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "El usuario no existe.");
        return cuenta;
    }

    private void exigirAdmin(Usuario u) {
        if (u == null || !u.isActivo() || !Roles.canonico(u.getRol()).filter("ADMIN"::equals).isPresent())
            throw new AccessDeniedException("Se requiere una cuenta de administrador activa.");
    }
}
