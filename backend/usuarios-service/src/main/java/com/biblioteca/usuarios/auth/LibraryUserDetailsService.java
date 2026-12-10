
package com.biblioteca.usuarios.auth;

import com.biblioteca.usuarios.usuario.Usuario;
import com.biblioteca.usuarios.usuario.UsuarioRepository;

import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

/** Carga el usuario por correo para que Spring Security compruebe la contraseña en el login. */
@Service
public class LibraryUserDetailsService implements UserDetailsService {

    private final UsuarioRepository usuarioRepository;

    public LibraryUserDetailsService(UsuarioRepository usuarioRepository) {
        this.usuarioRepository = usuarioRepository;
    }

    /** Busca la cuenta por correo (sin distinguir mayúsculas); si no existe, el login falla con 401. */
    @Override
    public UserDetails loadUserByUsername(String email) {

        Usuario usuario = usuarioRepository
            .findByEmailIgnoreCase(email.trim())
            .orElseThrow(() ->
                new UsernameNotFoundException("Credenciales incorrectas.")
            );

        return new LibraryUserDetails(usuario);
    }
}
