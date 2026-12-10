package com.biblioteca.usuarios.auth;

import com.biblioteca.usuarios.usuario.Roles;
import com.biblioteca.usuarios.usuario.Usuario;
import com.biblioteca.comun.seguridad.UsuarioAutenticado;

import java.util.List;

import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UsernameNotFoundException;

/**
 * Adaptador entre la entidad Usuario y Spring Security: lo que el login necesita (correo, hash,
 * rol, activa) y los datos que van en el JWT (id, nombre, rol).
 */
public class LibraryUserDetails extends User implements UsuarioAutenticado {

    private static final long serialVersionUID = 1L;

    private final long id;
    private final String nombre;
    private final String role;

    // Recibimos directamente la entidad JPA Usuario
    public LibraryUserDetails(Usuario usuario) {
        this(usuario, canonicalRole(usuario.getRol()));
    }

    private LibraryUserDetails(Usuario usuario, String role) {

        // Inicializamos los datos que necesita Spring Security
        super(
            usuario.getEmail(),
            usuario.getPasswordHash(),
            usuario.isActivo(),
            true,
            true,
            true,
            List.of(new SimpleGrantedAuthority("ROLE_" + role))
        );

        // Guardamos nuestros datos adicionales
        this.id = usuario.getId();
        this.nombre = usuario.getNombre();
        this.role = role;
    }

    @Override
    public long getId() {
        return id;
    }

    @Override
    public String getNombre() {
        return nombre;
    }

    public String getRole() {
        return role;
    }

    @Override
    public String getEmail() {
        return getUsername();
    }

    @Override
    public String getRol() {
        return role;
    }

    private static String canonicalRole(String value) {
        return Roles.canonico(value).orElseThrow(() -> new UsernameNotFoundException("Rol no admitido."));
    }
}
