package com.biblioteca.usuarios.auth;

import com.biblioteca.usuarios.usuario.*;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.*;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class LibraryUserDetailsServiceUnitTests {
    @Mock UsuarioRepository usuarios;
    @Mock PasswordEncoder encoder;

    @Test void usuarioRecortadoConservaEstadoYMapeaRol() {
        Usuario u = new Usuario(); u.setEmail("ana@example.com"); u.setNombre("Ana"); u.setPasswordHash("hash");
        u.setActivo(false); u.setRol("bibliotecario"); ReflectionTestUtils.setField(u, "id", 7L);
        when(usuarios.findByEmailIgnoreCase("ana@example.com")).thenReturn(Optional.of(u));
        var detalles = new LibraryUserDetailsService(usuarios).loadUserByUsername("  ana@example.com  ");
        assertFalse(detalles.isEnabled());
        assertEquals("hash", detalles.getPassword());
        assertTrue(detalles.getAuthorities().stream().anyMatch(a -> a.getAuthority().equals("ROLE_LIBRARIAN")));
    }

    @Test void usuarioInexistenteORolDesconocidoSeRechaza() {
        when(usuarios.findByEmailIgnoreCase("ausente")).thenReturn(Optional.empty());
        var servicio = new LibraryUserDetailsService(usuarios);
        assertThrows(UsernameNotFoundException.class, () -> servicio.loadUserByUsername("ausente"));
        Usuario u = new Usuario(); u.setRol("OTRO");
        when(usuarios.findByEmailIgnoreCase("otro")).thenReturn(Optional.of(u));
        assertThrows(UsernameNotFoundException.class, () -> servicio.loadUserByUsername("otro"));
    }
}
